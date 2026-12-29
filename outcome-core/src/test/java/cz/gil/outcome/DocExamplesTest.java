package cz.gil.outcome;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compiles every fenced {@code java} block of README.md and docs/*.md, so that a wrong example
 * fails the build.
 *
 * <p>A block is a fragment, not a compilation unit. Its imports go to the top of a generated source
 * file, its type and method declarations become members of a class and its statements the body of a
 * method. If a block declares a method, its variables become fields, so that the method sees them.
 *
 * <p>Types and methods that the text takes for granted come from the preludes in
 * {@code src/test/resources/doc-examples}: {@code shared.prelude} for all documents and
 * {@code <document>.prelude} for one of them. The example is nested inside them, so its own
 * declarations hide those of a prelude.
 *
 * <p>A block that cannot compile on purpose has this comment on the line before the fence:
 * {@code <!-- doc-example: skip <reason> -->}.
 */
class DocExamplesTest {

    /** Far fewer blocks than this mean that the extraction is broken. Raise it as the documents grow. */
    private static final int EXPECTED_AT_LEAST = 300;

    private static final Pattern MARKER = Pattern.compile("<!--\\s*doc-example:\\s*(.*?)\\s*-->");
    private static final Pattern SKIP = Pattern.compile("skip\\s+(\\S.*)");
    private static final Pattern IMPORT = Pattern.compile("import\\s.*;.*");
    private static final Pattern LITERAL_OR_COMMENT = Pattern.compile(
        "\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])+'|//.*|/\\*.*?\\*/");
    private static final Pattern TYPE = Pattern.compile(
        "(?:(?:public|private|protected|static|final|abstract|sealed|non-sealed)\\s+)*"
            + "(?:class|interface|record|enum)\\s+\\w+.*");
    private static final Pattern METHOD = Pattern.compile(
        "(?!(?:return|new|else|throw|if|for|while|switch|try|do)\\b)"
            + "(?:(?:public|private|protected|static|final)\\s+)*[\\w.]+(?:<.*>)?\\s+\\w+\\(.*\\)\\s*(?:throws\\s.*)?\\{.*");
    private static final Pattern VARIABLE = Pattern.compile(
        "(?!(?:return|throw)\\b)(?:final\\s+)?[\\w.]+(?:<.*>)?(?:\\[])*\\s+\\w+\\s*[=;].*");

    /** A line of a document or a prelude; {@code number} counts from 1. */
    private record Line(String file, int number, String text) {
        String position() {
            return file + ":" + number;
        }
    }

    /** A block to compile; {@code fence} is the line with the opening fence. */
    private record Example(Line fence, List<Line> code) {
    }

    private record Document(List<Example> examples, List<Line> skipped, List<String> errors) {
    }

    // ---- Tests ----

    @Test
    void everyJavaBlockOfTheDocumentationCompiles() {
        Path root = projectRoot();
        List<Example> examples = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        int skipped = 0;
        int fences = 0;
        for (Path file : documents(root)) {
            List<String> lines = readLines(file);
            Document document = extract(root.relativize(file).toString().replace('\\', '/'), lines);
            assertThat(document.examples()).as("compiled java blocks of %s", file).isNotEmpty();
            examples.addAll(document.examples());
            errors.addAll(document.errors());
            skipped += document.skipped().size();
            // Counted independently of the extraction, indented fences included.
            fences += (int) lines.stream().filter(line -> line.contains("```java")).count();
        }

        assertThat(examples.size() + skipped).as("java blocks found").isEqualTo(fences);
        assertThat(examples.size()).as("java blocks compiled").isGreaterThanOrEqualTo(EXPECTED_AT_LEAST);

        errors.addAll(compile(examples));
        assertThat(errors).as("errors in documentation examples").isEmpty();
    }

    @Test
    void wrongExampleIsReportedWithFileAndLine() {
        Document document = extract("docs/sample.md", List.of(
            "Text.",
            "```java",
            "Outcome<Integer> ok = Outcome.success(1);",
            "Outcome<Integer> wrong = ok.map(n -> \"text\");",
            "```"));

        assertThat(document.errors()).isEmpty();
        assertThat(compile(document.examples())).singleElement().asString()
            .startsWith("docs/sample.md:4: ")
            .contains("(block at docs/sample.md:2)");
    }

    @Test
    void declarationsAndStatementsMayBeMixedInOneBlock() {
        Document document = extract("docs/sample.md", List.of(
            "```java",
            "import java.util.Map;",
            "",
            "sealed interface Shape permits Square {}",
            "record Square(int side) implements Shape {}",
            "Map<String, Square> squares = Map.of(\"a\", new Square(2)); // a field, { ignored",
            "",
            "Outcome<Square> find(String name) {",
            "    return Outcome.of(() -> squares.get(name));",
            "}",
            "",
            "find(\"a\").peek(square -> System.out.println(square.side()));",
            "```"));

        assertThat(document.errors()).isEmpty();
        assertThat(compile(document.examples())).isEmpty();
    }

    @Test
    void markerSkipsABlockOnlyWithAReasonAndRightBeforeTheFence() {
        Document document = extract("docs/sample.md", List.of(
            "<!-- doc-example: skip needs Java 21 -->",
            "```java",
            "not java",
            "```",
            "<!-- doc-example: skip -->",
            "```java",
            "```",
            "<!-- doc-example: skip too far away -->",
            "",
            "```java",
            "```"));

        assertThat(document.skipped()).extracting(Line::position).containsExactly("docs/sample.md:2");
        assertThat(document.examples()).hasSize(2);
        assertThat(document.errors()).hasSize(2)
            .anySatisfy(error -> assertThat(error).startsWith("docs/sample.md:5: "))
            .anySatisfy(error -> assertThat(error).startsWith("docs/sample.md:8: "));
    }

    // ---- Extraction ----

    private static Document extract(String file, List<String> lines) {
        Document document = new Document(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        for (int i = 0; i < lines.size(); i++) {
            String text = lines.get(i).strip();
            Matcher marker = MARKER.matcher(text);
            if (marker.matches()) {
                boolean beforeFence = i + 1 < lines.size() && isJavaFence(lines.get(i + 1));
                if (!beforeFence || !SKIP.matcher(marker.group(1)).matches()) {
                    document.errors().add(file + ":" + (i + 1)
                        + ": a marker needs the form 'skip <reason>' and a java block on the next line");
                }
            }
            if (!text.startsWith("```")) {
                continue;
            }
            Line fence = new Line(file, i + 1, text);
            List<Line> code = new ArrayList<>();
            for (i++; i < lines.size() && !lines.get(i).strip().equals("```"); i++) {
                code.add(new Line(file, i + 1, lines.get(i)));
            }
            if (i == lines.size()) {
                document.errors().add(fence.position() + ": the block is not closed");
            }
            if (isJavaFence(fence.text())) {
                if (isSkipped(lines, fence)) {
                    document.skipped().add(fence);
                } else {
                    document.examples().add(new Example(fence, code));
                }
            }
        }
        return document;
    }

    private static boolean isJavaFence(String line) {
        return line.strip().equals("```java");
    }

    private static boolean isSkipped(List<String> lines, Line fence) {
        if (fence.number() < 2) {
            return false;
        }
        Matcher marker = MARKER.matcher(lines.get(fence.number() - 2).strip());
        return marker.matches() && SKIP.matcher(marker.group(1)).matches();
    }

    // ---- Generated sources ----

    /** The compilation unit of one example; remembers where each of its lines comes from. */
    private static final class Source extends SimpleJavaFileObject {

        private final Example example;
        private final List<Line> lines = new ArrayList<>();

        Source(int index, Example example) {
            super(URI.create("string:///docexample/e" + index + "/SharedPrelude_.java"), Kind.SOURCE);
            this.example = example;

            List<Line> shared = prelude("shared");
            String name = Path.of(example.fence().file()).getFileName().toString().replace(".md", "");
            List<Line> own = prelude(name);
            List<Line> fields = new ArrayList<>();
            List<Line> statements = new ArrayList<>();
            split(example.code(), fields, statements);

            generated("package docexample.e" + index + ";");
            generated("import cz.gil.outcome.*;");
            Stream.of(shared, own, example.code()).forEach(part -> addImports(part, true));
            generated("class SharedPrelude_ {");
            addImports(shared, false);
            generated("class DocumentPrelude_ {");
            addImports(own, false);
            generated("class Example_ {");
            lines.addAll(fields);
            generated("void example() throws Throwable {");
            lines.addAll(statements);
            generated("}}}}");
        }

        private void generated(String text) {
            lines.add(new Line("generated code of " + example.fence().position(), lines.size() + 1, text));
        }

        /** Adds the imports of a part, or everything but them. */
        private void addImports(List<Line> part, boolean imports) {
            part.stream().filter(line -> isImport(line) == imports).forEach(lines::add);
        }

        Line origin(long line) {
            return line >= 1 && line <= lines.size() ? lines.get((int) line - 1) : example.fence();
        }

        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return lines.stream().map(Line::text).collect(Collectors.joining("\n"));
        }
    }

    private static boolean isImport(Line line) {
        return IMPORT.matcher(line.text()).matches();
    }

    /** Divides a block into class members and statements, one top-level construct after another. */
    private static void split(List<Line> code, List<Line> members, List<Line> statements) {
        List<List<Line>> chunks = new ArrayList<>();
        List<Line> chunk = new ArrayList<>();
        int depth = 0;
        for (Line line : code) {
            String text = withoutLiterals(line);
            if (isImport(line) || (chunk.isEmpty() && text.isBlank())) {
                continue;
            }
            chunk.add(line);
            for (char c : text.toCharArray()) {
                depth += "({[".indexOf(c) >= 0 ? 1 : ")}]".indexOf(c) >= 0 ? -1 : 0;
            }
            if (depth == 0 && (text.endsWith(";") || text.endsWith("}"))) {
                chunks.add(chunk);
                chunk = new ArrayList<>();
            }
        }
        if (!chunk.isEmpty()) {
            chunks.add(chunk);
        }
        boolean hasMethod = chunks.stream().anyMatch(c -> METHOD.matcher(joined(c)).matches());
        for (List<Line> c : chunks) {
            String text = joined(c);
            boolean member = TYPE.matcher(text).matches() || METHOD.matcher(text).matches()
                || (hasMethod && VARIABLE.matcher(text).matches());
            (member ? members : statements).addAll(c);
        }
    }

    private static String withoutLiterals(Line line) {
        return LITERAL_OR_COMMENT.matcher(line.text())
            .replaceAll(match -> match.group().startsWith("/") ? "" : "0").strip();
    }

    /** The head of a construct, up to its first brace, on one line. */
    private static String joined(List<Line> chunk) {
        String text = chunk.stream().map(DocExamplesTest::withoutLiterals).collect(Collectors.joining(" "));
        int brace = text.indexOf('{');
        return brace < 0 ? text : text.substring(0, brace + 1);
    }

    // ---- Compilation ----

    /** Compiles the examples for Java 17 in memory and returns the errors with their position. */
    private static List<String> compile(List<Example> examples) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler).as("the Java compiler; the tests need a JDK").isNotNull();

        Map<URI, Source> sources = new LinkedHashMap<>();
        for (Example example : examples) {
            Source source = new Source(sources.size() + 1, example);
            sources.put(source.toUri(), source);
        }
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        List<String> options = List.of("--release", "17", "-proc:none", "-Xmaxerrs", "10000",
            "-classpath", locationOf(Outcome.class) + System.getProperty("path.separator") + locationOf(io.vavr.Value.class));
        boolean success;
        try (StandardJavaFileManager files = compiler.getStandardFileManager(diagnostics, Locale.ROOT, null)) {
            success = compiler.getTask(null, new DiscardingFileManager(files), diagnostics, options, null,
                sources.values()).call();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        List<String> errors = diagnostics.getDiagnostics().stream()
            .filter(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR)
            .map(diagnostic -> describe(diagnostic, sources))
            .toList();
        assertThat(errors.isEmpty()).as("compiler result matches its errors %s", errors).isEqualTo(success);
        return errors;
    }

    private static String describe(Diagnostic<? extends JavaFileObject> diagnostic, Map<URI, Source> sources) {
        String message = diagnostic.getMessage(Locale.ROOT);
        Source source = diagnostic.getSource() == null ? null : sources.get(diagnostic.getSource().toUri());
        if (source == null) {
            return message;
        }
        Line origin = source.origin(diagnostic.getLineNumber());
        return origin.position() + ": " + message + " (block at " + source.example.fence().position() + ")"
            + "\n    " + origin.text().strip();
    }

    /** Keeps the class files of the examples out of the file system. */
    private static final class DiscardingFileManager extends ForwardingJavaFileManager<JavaFileManager> {

        DiscardingFileManager(JavaFileManager files) {
            super(files);
        }

        @Override
        public JavaFileObject getJavaFileForOutput(
                Location location, String className, JavaFileObject.Kind kind, FileObject sibling) {
            return new SimpleJavaFileObject(URI.create("discard:///" + className.replace('.', '/') + kind.extension), kind) {
                @Override
                public OutputStream openOutputStream() {
                    return OutputStream.nullOutputStream();
                }
            };
        }
    }

    private static Path locationOf(Class<?> type) {
        try {
            return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- Files ----

    private static Path projectRoot() {
        Path start = Path.of("").toAbsolutePath();
        for (Path dir = start; dir != null; dir = dir.getParent()) {
            if (Files.isRegularFile(dir.resolve("README.md")) && Files.isDirectory(dir.resolve("docs"))) {
                return dir;
            }
        }
        throw new IllegalStateException("no directory with README.md and docs above " + start);
    }

    private static List<Path> documents(Path root) {
        try (Stream<Path> docs = Files.list(root.resolve("docs"))) {
            return Stream.concat(Stream.of(root.resolve("README.md")),
                docs.filter(file -> file.toString().endsWith(".md")).sorted()).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The lines of a prelude; a document without one gets none. */
    private static List<Line> prelude(String name) {
        Path file = projectRoot().resolve("outcome-core/src/test/resources/doc-examples/" + name + ".prelude");
        if (!Files.exists(file)) {
            return List.of();
        }
        List<Line> lines = new ArrayList<>();
        for (String text : readLines(file)) {
            lines.add(new Line(name + ".prelude", lines.size() + 1, text));
        }
        return lines;
    }

    private static List<String> readLines(Path file) {
        try {
            return Files.readAllLines(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
