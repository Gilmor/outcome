package cz.gil.outcome;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import cz.gil.outcome.Cause.ExceptionalCause;
import cz.gil.outcome.Cause.SimpleCause;

class CauseExceptionTest {

    // --- Task 3.2: Construction from SimpleCause ---

    @Test
    void shouldReturnCauseMessageWhenConstructedFromSimpleCause() {
        Cause cause = Cause.of("something went wrong");
        CauseException ex = new CauseException(cause);

        assertThat(ex.getMessage()).isEqualTo("something went wrong");
        assertThat(ex.cause()).isSameAs(cause);
    }

    // --- Task 3.3: Construction from ExceptionalCause — exception chain (AC #3) ---

    @Test
    void shouldExposeOriginalThrowableViaGetCauseWhenConstructedFromExceptionalCause() {
        IOException ioEx = new IOException("disk full");
        Cause cause = Cause.of("write failed", ioEx);
        CauseException ex = new CauseException(cause);

        assertThat(ex.getMessage()).isEqualTo("write failed");
        assertThat(ex.cause()).isSameAs(cause);
        assertThat(ex.getCause()).isSameAs(ioEx);
    }

    // --- Task 3.4: Construction from CompositeCause ---

    @Test
    void shouldWrapCompositeCauseWithJoinedMessage() {
        Cause composite = Cause.all(Cause.of("a"), Cause.of("b"), Cause.of("c"));
        CauseException ex = new CauseException(composite);

        assertThat(ex.getMessage()).isEqualTo("a; b; c");
        assertThat(ex.cause()).isSameAs(composite);
        assertThat(ex.getCause()).isNull();
    }

    // --- Task 3.5: Construction from custom sealed hierarchy Cause ---

    sealed interface TestError extends Cause {
        record NotFound(String message) implements TestError {}
    }

    @Test
    void shouldWrapCustomSealedHierarchyCause() {
        TestError notFound = new TestError.NotFound("item 42");
        CauseException ex = new CauseException(notFound);

        assertThat(ex.getMessage()).isEqualTo("item 42");
        assertThat(ex.cause()).isSameAs(notFound);
        assertThat(ex.getCause()).isNull();
    }

    // --- Task 3.6: Cause.toException() default method on all built-in types (AC #5) ---

    @Test
    void shouldCreateCauseExceptionViaToExceptionOnSimpleCause() {
        Cause cause = Cause.of("error");
        CauseException ex = cause.toException();

        assertThat(ex.cause()).isSameAs(cause);
        assertThat(ex.getMessage()).isEqualTo("error");
    }

    @Test
    void shouldCreateCauseExceptionViaToExceptionOnExceptionalCause() {
        IOException ioEx = new IOException("fail");
        Cause cause = Cause.of("wrapped", ioEx);
        CauseException ex = cause.toException();

        assertThat(ex.cause()).isSameAs(cause);
        assertThat(ex.getCause()).isSameAs(ioEx);
    }

    @Test
    void shouldCreateCauseExceptionViaToExceptionOnCompositeCause() {
        Cause composite = Cause.all(Cause.of("x"), Cause.of("y"));
        CauseException ex = composite.toException();

        assertThat(ex.cause()).isSameAs(composite);
        assertThat(ex.getMessage()).isEqualTo("x; y");
    }

    @Test
    void shouldCreateCauseExceptionViaToExceptionOnCustomSealedHierarchy() {
        TestError notFound = new TestError.NotFound("item 42");
        CauseException ex = notFound.toException();

        assertThat(ex.cause()).isSameAs(notFound);
        assertThat(ex.getMessage()).isEqualTo("item 42");
    }

    // --- Task 3.7: CauseException is a RuntimeException (AC #4) ---

    @Test
    void shouldBeRuntimeException() {
        CauseException ex = new CauseException(Cause.of("test"));

        assertThat(ex).isInstanceOf(RuntimeException.class);
        assertThat(ex).isInstanceOf(Exception.class);
        assertThat(ex).isInstanceOf(Throwable.class);
    }

    // --- Task 3.8: Null Cause rejection ---

    @Test
    void shouldRejectNullCauseInConstructor() {
        assertThatThrownBy(() -> new CauseException(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("cause must not be null");
    }

    // --- Task 3.9: Serialization round-trip ---

    @Test
    void shouldSurviveSerializationRoundTrip() throws Exception {
        Cause cause = Cause.of("serialized error");
        CauseException original = new CauseException(cause);

        CauseException deserialized = serializationRoundTrip(original);

        assertThat(deserialized.getMessage()).isEqualTo("serialized error");
        assertThat(deserialized.cause()).isEqualTo(cause);
        assertThat(deserialized).isInstanceOf(RuntimeException.class);
    }

    @Test
    void shouldSurviveSerializationRoundTripWithCompositeCause() throws Exception {
        Cause composite = Cause.all(Cause.of("a"), Cause.of("b"));
        CauseException original = new CauseException(composite);

        CauseException deserialized = serializationRoundTrip(original);

        assertThat(deserialized.getMessage()).isEqualTo("a; b");
        assertThat(deserialized.cause()).isInstanceOf(CompositeCause.class);
        assertThat(deserialized.cause()).isEqualTo(composite);
        assertThat(deserialized.getCause()).isNull();
    }

    @Test
    void shouldSurviveSerializationRoundTripWithExceptionalCause() throws Exception {
        IOException ioEx = new IOException("disk full");
        Cause cause = Cause.of("write failed", ioEx);
        CauseException original = new CauseException(cause);

        CauseException deserialized = serializationRoundTrip(original);

        assertThat(deserialized.getMessage()).isEqualTo("write failed");
        assertThat(deserialized.cause()).isInstanceOf(ExceptionalCause.class);
        assertThat(deserialized.getCause()).isInstanceOf(IOException.class);
        assertThat(deserialized.getCause().getMessage()).isEqualTo("disk full");
    }

    // --- Task 3.10: Pattern matching recovery ---

    @Test
    void shouldSupportPatternMatchingRecoveryViaCatch() {
        TestError notFound = new TestError.NotFound("item 42");
        CauseException thrown = new CauseException(notFound);

        try {
            throw thrown;
        } catch (CauseException e) {
            assertThat(e.cause()).isInstanceOf(TestError.NotFound.class);
            if (e.cause() instanceof TestError.NotFound nf) {
                assertThat(nf.message()).isEqualTo("item 42");
            }
        }
    }

    // --- equals, hashCode, toString (AC #6) ---

    @Test
    void shouldBeEqualWhenWrappingSameCause() {
        Cause cause = Cause.of("error");
        CauseException a = new CauseException(cause);
        CauseException b = new CauseException(cause);

        assertThat(a).isEqualTo(b);
        assertThat(a.hashCode()).isEqualTo(b.hashCode());
    }

    @Test
    void shouldNotBeEqualWhenWrappingDifferentCauses() {
        CauseException a = new CauseException(Cause.of("error1"));
        CauseException b = new CauseException(Cause.of("error2"));

        assertThat(a).isNotEqualTo(b);
    }

    @Test
    void shouldProduceMeaningfulToString() {
        Cause cause = Cause.of("something broke");
        CauseException ex = new CauseException(cause);

        assertThat(ex.toString()).contains("CauseException");
        assertThat(ex.toString()).contains("something broke");
    }

    // --- causes written by users ---

    /** A custom cause; a null supplier result means "throws". */
    private record Custom(String text, java.util.function.Supplier<Optional<Throwable>> behind) implements Cause {
        @Override public String message() {
            if (text == null) throw new IllegalStateException("message throws");
            return text;
        }

        @Override public Optional<Throwable> exception() {
            return behind.get();
        }

        @Override public String toString() {
            return "Custom";
        }
    }

    @Test
    void shouldChainTheExceptionOfACustomCause() {
        IOException io = new IOException("io");

        assertThat(new Custom("m", () -> Optional.of(io)).toException()).hasCause(io);
        assertThat(new Custom("m", Optional::empty).toException()).hasNoCause();
    }

    @Test
    void shouldSurviveACustomCauseWithABrokenException() {
        Cause throwing = new Custom("m", () -> { throw new IllegalStateException("exception throws"); });
        Cause returnsNull = new Custom("m", () -> null);

        assertThat(throwing.toException()).hasNoCause().hasMessage("m");
        assertThat(returnsNull.toException()).hasNoCause().hasMessage("m");
    }

    @Test
    void shouldCarryACauseWhoseMessageThrows() {
        IOException io = new IOException("io");
        Cause broken = new Custom(null, () -> Optional.of(io));

        CauseException ex = broken.toException();

        assertThat(ex.cause()).isSameAs(broken);
        assertThat(ex).hasMessage(Custom.class.getName()).hasCause(io)
            .hasToString("CauseException(" + Custom.class.getName() + ")");
        assertThat(Outcome.fromTry(Outcome.failure(broken).toTry()).causeOption().get()).isSameAs(broken);
    }

    @Test
    void shouldFailTheStageWithTheOriginalCauseWhenItsMessageThrows() {
        Cause broken = new Custom(null, Optional::empty);
        AsyncOutcome.Promise<String> later = AsyncOutcome.promise();

        for (AsyncOutcome<String> ao : java.util.List.of(later.outcome(), AsyncOutcome.<String>failure(broken))) {
            CompletableFuture<String> stage = ao.toCompletionStage().toCompletableFuture();
            CompletableFuture<String> derived = stage.thenApply(v -> v);
            later.fail(broken);

            for (CompletableFuture<String> failed : java.util.List.of(stage, derived)) {
                assertThatThrownBy(() -> failed.get(5, TimeUnit.SECONDS))
                    .isInstanceOfSatisfying(ExecutionException.class, e -> assertThat(e.getCause())
                        .isInstanceOfSatisfying(CauseException.class, c -> assertThat(c.cause()).isSameAs(broken)));
            }
            assertThat(AsyncOutcome.of(derived).join().causeOption().get()).isSameAs(broken);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T serializationRoundTrip(T object) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ObjectOutputStream oos = new ObjectOutputStream(baos)) {
            oos.writeObject(object);
        }
        ByteArrayInputStream bais = new ByteArrayInputStream(baos.toByteArray());
        try (ObjectInputStream ois = new ObjectInputStream(bais)) {
            return (T) ois.readObject();
        }
    }
}
