package cz.gil.outcome;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.function.Supplier;

import io.vavr.Tuple;
import io.vavr.Tuple2;
import io.vavr.Tuple3;
import io.vavr.Tuple4;
import io.vavr.Tuple5;
import io.vavr.Tuple6;
import io.vavr.Tuple7;
import io.vavr.Tuple8;
import io.vavr.collection.List;
import io.vavr.collection.Seq;
import org.junit.jupiter.api.Test;

/**
 * What the signatures accept: a function that throws a checked exception, a subtype of the target
 * type, a variable of a JDK type. A signature that gets narrower fails the compilation of this class.
 */
class ArgumentTypesTest {

    private record MyCause(String message) implements Cause {}

    private static final Duration WAIT = Duration.ofSeconds(10);
    private static final Executor DIRECT = Runnable::run;
    private static final Path MISSING = Path.of("no", "such", "file");
    private static final Outcome<Number> ONE = Outcome.success(1);

    private final AsyncOutcome<Integer> one = AsyncOutcome.success(1);
    private final AsyncOutcome<? extends Number> wildcard = one;
    private final AsyncOutcome<Number> failed = AsyncOutcome.failure(Cause.of("failed"));

    @Test
    void shouldAcceptSuppliersThatThrowCheckedExceptions() {
        Callable<String> callable = () -> Files.readString(MISSING);

        for (AsyncOutcome<String> ao : List.of(
                AsyncOutcome.supply(() -> Files.readString(MISSING), DIRECT),
                AsyncOutcome.supply(callable::call, DIRECT),
                AsyncOutcome.<String>supplyOutcome(() -> Outcome.success(Files.readString(MISSING)), DIRECT))) {
            assertThat(ao.join(WAIT).causeOption().get().exception().get()).isInstanceOf(NoSuchFileException.class);
        }
    }

    @Test
    void shouldAcceptJdkFunctionsAsMethodReferences() {
        Supplier<Integer> supplier = () -> 1;
        Function<Object, String> function = o -> "f" + o;
        Supplier<Outcome<Integer>> fallback = () -> Outcome.success(2);

        assertThat(AsyncOutcome.supply(supplier::get, DIRECT).map(function::apply).join(WAIT))
            .isEqualTo(Outcome.success("f1"));
        assertThat(Outcome.<Integer>failure(Cause.of("x")).orElse(fallback::get)).isEqualTo(Outcome.success(2));
    }

    @Test
    void shouldAcceptErrorMapperOfWiderInputAndNarrowerResult() {
        CompletableFuture<Integer> source = CompletableFuture.failedFuture(new IllegalStateException("boom"));
        Function<Throwable, MyCause> narrower = t -> new MyCause(t.getMessage());
        Function<Object, Cause> wider = o -> Cause.of("" + o.getClass().getSimpleName());

        AsyncOutcome<Number> a = AsyncOutcome.of(source, narrower);
        AsyncOutcome<Number> b = AsyncOutcome.of(source, wider);

        assertThat(a.join(WAIT)).isEqualTo(Outcome.failure(new MyCause("boom")));
        assertThat(b.join(WAIT)).isEqualTo(Outcome.failure(Cause.of("IllegalStateException")));
    }

    @Test
    void shouldAcceptSubtypesInFactories() {
        CompletableFuture<Integer> cf = CompletableFuture.completedFuture(1);
        CompletableFuture<Outcome<Integer>> outcomes = CompletableFuture.completedFuture(Outcome.success(1));
        Outcome.CheckedSupplier<Integer> supplier = () -> 1;
        Outcome.CheckedSupplier<Outcome<Integer>> outcomeSupplier = () -> Outcome.success(1);

        AsyncOutcome<Number> of = AsyncOutcome.of(cf);
        AsyncOutcome<Number> fromCompletableFuture = AsyncOutcome.fromCompletableFuture(outcomes);
        AsyncOutcome<Number> supply = AsyncOutcome.supply(supplier, DIRECT);
        AsyncOutcome<Number> supplyOutcome = AsyncOutcome.supplyOutcome(outcomeSupplier, DIRECT);

        assertAllOne(of, fromCompletableFuture, supply, supplyOutcome);
    }

    @Test
    void shouldAcceptSubtypesFromFunctions() {
        CompletableFuture<Integer> cf = CompletableFuture.completedFuture(1);
        CompletableFuture<? extends Number> cfWildcard = cf;

        AsyncOutcome<Number> flatMapAsync = one.flatMapAsync(i -> one);
        AsyncOutcome<Number> flatMapAsyncWildcard = one.flatMapAsync(i -> wildcard, DIRECT);
        AsyncOutcome<Number> mapAsync = one.mapAsync(i -> cf);
        AsyncOutcome<Number> mapAsyncWildcard = one.mapAsync(i -> cfWildcard, DIRECT);

        assertAllOne(flatMapAsync, flatMapAsyncWildcard, mapAsync, mapAsyncWildcard,
            failed.recoverAsync(c -> cf), failed.recoverAsync(c -> cfWildcard, DIRECT),
            failed.recoverWithAsync(c -> one), failed.recoverWithAsync(c -> wildcard, DIRECT),
            failed.orElse(one), failed.orElse(() -> one), failed.orElse(() -> wildcard, DIRECT));
    }

    @Test
    void shouldAcceptSubtypesInCombinators() {
        AsyncOutcome<Number> number = AsyncOutcome.success(2);
        java.util.List<AsyncOutcome<Integer>> ints = java.util.List.of(one);
        java.util.List<? extends AsyncOutcome<? extends Number>> wildcards = ints;
        java.util.List<Outcome<Integer>> outcomes = java.util.List.of(Outcome.success(1));

        AsyncOutcome<Number> firstSuccess = AsyncOutcome.firstSuccess(one, number);
        AsyncOutcome<Number> firstSuccessList = AsyncOutcome.firstSuccess(ints);
        AsyncOutcome<Number> any = AsyncOutcome.any(one, number, wildcard);
        AsyncOutcome<Seq<Number>> sequence = AsyncOutcome.sequence(ints);
        AsyncOutcome<Seq<Number>> accumulated = AsyncOutcome.sequenceAccumulating(wildcards);
        AsyncOutcome<Seq<Number>> traverse = AsyncOutcome.traverse(ints, ao -> ao);
        AsyncOutcome<Seq<Number>> traverseAccumulating = AsyncOutcome.traverseAccumulating(wildcards, ao -> ao);
        Outcome<Seq<Number>> sync = Outcome.sequence(outcomes);
        Outcome<Seq<Number>> syncAccumulated = Outcome.sequenceAccumulating(outcomes);
        Outcome<Seq<Number>> syncTraverse = Outcome.traverse(outcomes, o -> o);
        Outcome<Seq<Number>> syncTraverseAccumulating = Outcome.traverseAccumulating(outcomes, o -> o);
        AsyncOutcome<Tuple2<Number, Object>> zip = AsyncOutcome.zip(one, AsyncOutcome.success("a"));
        AsyncOutcome<Tuple2<Number, Object>> zipAccumulating = AsyncOutcome.zipAccumulating(wildcard, one);

        assertAllOne(firstSuccess, firstSuccessList, any, sequence.map(Seq::head), accumulated.map(Seq::head),
            traverse.map(Seq::head), traverseAccumulating.map(Seq::head));
        assertThat(List.of(sync, syncAccumulated, syncTraverse, syncTraverseAccumulating))
            .containsOnly(Outcome.success(List.of(1)));
        assertThat(zip.join(WAIT)).isEqualTo(Outcome.success(Tuple.of(1, "a")));
        assertThat(zipAccumulating.join(WAIT)).isEqualTo(Outcome.success(Tuple.of(1, 1)));
    }

    /** The wildcards must not cost an ordinary call its inferred type. */
    @Test
    void shouldStillInferTypesWithoutATarget() {
        CompletableFuture<String> cf = CompletableFuture.completedFuture("abc");

        int length = AsyncOutcome.supply(() -> "abc", DIRECT).map(String::length).join(WAIT).get();
        int ofLength = AsyncOutcome.of(cf).map(String::length).join(WAIT).get();
        int flat = one.flatMapAsync(i -> AsyncOutcome.success("abc")).map(String::length).join(WAIT).get();
        int async = one.mapAsync(i -> cf).map(String::length).join(WAIT).get();
        int raced = AsyncOutcome.firstSuccess(AsyncOutcome.of(cf), AsyncOutcome.success("x"))
            .map(String::length).join(WAIT).get();
        int any = AsyncOutcome.any(AsyncOutcome.success("abc")).map(String::length).join(WAIT).get();
        int head = AsyncOutcome.sequence(List.of(AsyncOutcome.of(cf))).map(s -> s.head().length()).join(WAIT).get();
        int mapped = AsyncOutcome.traverse(List.of(1, 2), i -> AsyncOutcome.success("abc"))
            .map(s -> s.head().length()).join(WAIT).get();
        int zipped = AsyncOutcome.zip(AsyncOutcome.of(cf), one).map(t -> t._1.length() * t._2).join(WAIT).get();
        int sync = Outcome.traverse(List.of(1, 2), i -> Outcome.success("abc")).map(s -> s.head().length()).get();
        int syncZipped = Outcome.zip(Outcome.success("abc"), Outcome.success(1)).map(t -> t._1.length() * t._2).get();
        int syncAccumulated = Outcome.zipAccumulating(Outcome.of(() -> "abc"), Outcome.success(1), Outcome.success('x'))
            .map(t -> t._1.length() * t._2).get();

        assertThat(List.of(length, ofLength, flat, async, raced, any, head, mapped, zipped, sync, syncZipped,
            syncAccumulated)).containsOnly(3);
    }

    @Test
    void shouldAcceptSubtypesInZipOfOutcomes() {
        Outcome<Integer> i = Outcome.success(1);
        Outcome<? extends Number> w = i;
        Outcome<Number> n = ONE;

        Outcome<Tuple2<Number, Object>> two = Outcome.zip(i, w);
        Outcome<Tuple3<Number, Object, Number>> three = Outcome.zip(i, w, n);
        Outcome<Tuple4<Number, Object, Number, Number>> four = Outcome.zip(i, w, n, i);
        Outcome<Tuple5<Number, Object, Number, Number, Number>> five = Outcome.zip(i, w, n, i, w);
        Outcome<Tuple6<Number, Object, Number, Number, Number, Number>> six = Outcome.zip(i, w, n, i, w, i);
        Outcome<Tuple7<Number, Object, Number, Number, Number, Number, Object>> seven =
            Outcome.zip(i, w, n, i, w, i, i);
        Outcome<Tuple8<Number, Object, Number, Number, Number, Number, Object, Number>> eight =
            Outcome.zip(i, w, n, i, w, i, i, w);
        Outcome<Tuple2<Number, Object>> twoAccumulating = Outcome.zipAccumulating(i, w);
        Outcome<Tuple3<Number, Object, Number>> threeAccumulating = Outcome.zipAccumulating(i, w, n);
        Outcome<Tuple4<Number, Object, Number, Number>> fourAccumulating = Outcome.zipAccumulating(i, w, n, i);
        Outcome<Tuple5<Number, Object, Number, Number, Number>> fiveAccumulating =
            Outcome.zipAccumulating(i, w, n, i, w);
        Outcome<Tuple6<Number, Object, Number, Number, Number, Number>> sixAccumulating =
            Outcome.zipAccumulating(i, w, n, i, w, i);
        Outcome<Tuple7<Number, Object, Number, Number, Number, Number, Object>> sevenAccumulating =
            Outcome.zipAccumulating(i, w, n, i, w, i, i);
        Outcome<Tuple8<Number, Object, Number, Number, Number, Number, Object, Number>> eightAccumulating =
            Outcome.zipAccumulating(i, w, n, i, w, i, i, w);

        assertThat(List.of(two, twoAccumulating)).containsOnly(Outcome.success(Tuple.of(1, 1)));
        assertThat(List.of(three, threeAccumulating)).containsOnly(Outcome.success(Tuple.of(1, 1, 1)));
        assertThat(List.of(four, fourAccumulating)).containsOnly(Outcome.success(Tuple.of(1, 1, 1, 1)));
        assertThat(List.of(five, fiveAccumulating)).containsOnly(Outcome.success(Tuple.of(1, 1, 1, 1, 1)));
        assertThat(List.of(six, sixAccumulating)).containsOnly(Outcome.success(Tuple.of(1, 1, 1, 1, 1, 1)));
        assertThat(List.of(seven, sevenAccumulating)).containsOnly(Outcome.success(Tuple.of(1, 1, 1, 1, 1, 1, 1)));
        assertThat(List.of(eight, eightAccumulating))
            .containsOnly(Outcome.success(Tuple.of(1, 1, 1, 1, 1, 1, 1, 1)));
    }

    @SafeVarargs
    private static void assertAllOne(AsyncOutcome<Number>... results) {
        assertThat(results).allSatisfy(result -> assertThat(result.join(WAIT)).isEqualTo(ONE));
    }
}
