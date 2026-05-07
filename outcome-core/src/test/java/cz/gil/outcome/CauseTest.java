package cz.gil.outcome;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import cz.gil.outcome.Cause.ExceptionalCause;
import cz.gil.outcome.Cause.SimpleCause;

class CauseTest {

    // --- Task 5.1: Cause.of(String) creates SimpleCause ---

    @Test
    void shouldCreateSimpleCauseWhenCalledWithString() {
        Cause cause = Cause.of("something went wrong");

        assertThat(cause).isInstanceOf(SimpleCause.class);
        assertThat(cause.message()).isEqualTo("something went wrong");
    }

    // --- Task 5.2: Cause.of(Throwable) creates ExceptionalCause ---

    @Test
    void shouldCreateExceptionalCauseWhenCalledWithThrowable() {
        IOException ex = new IOException("disk full");
        Cause cause = Cause.of(ex);

        assertThat(cause).isInstanceOf(ExceptionalCause.class);
        assertThat(cause.message()).isEqualTo("disk full");
        assertThat(((ExceptionalCause) cause).throwable()).isSameAs(ex);
    }

    // --- Task 5.3: Cause.of(String, Throwable) creates ExceptionalCause with custom message ---

    @Test
    void shouldCreateExceptionalCauseWithCustomMessageWhenCalledWithStringAndThrowable() {
        IOException ex = new IOException("disk full");
        Cause cause = Cause.of("file write failed", ex);

        assertThat(cause).isInstanceOf(ExceptionalCause.class);
        assertThat(cause.message()).isEqualTo("file write failed");
        assertThat(((ExceptionalCause) cause).throwable()).isSameAs(ex);
    }

    // --- Task 5.4: Cause.of(Throwable) with null message falls back to class name ---

    @Test
    void shouldUseClassNameAsFallbackWhenThrowableMessageIsNull() {
        NullPointerException npe = new NullPointerException();
        Cause cause = Cause.of(npe);

        assertThat(cause.message()).isEqualTo("java.lang.NullPointerException");
    }

    // --- Task 5.5: equals/hashCode for SimpleCause ---

    @Test
    void shouldBeEqualWhenSimpleCausesHaveSameMessage() {
        Cause a = Cause.of("error");
        Cause b = Cause.of("error");

        assertThat(a).isEqualTo(b);
        assertThat(a.hashCode()).isEqualTo(b.hashCode());
    }

    @Test
    void shouldNotBeEqualWhenSimpleCausesHaveDifferentMessages() {
        Cause a = Cause.of("error1");
        Cause b = Cause.of("error2");

        assertThat(a).isNotEqualTo(b);
    }

    // --- Task 5.6: equals/hashCode for ExceptionalCause ---

    @Test
    void shouldBeEqualWhenExceptionalCausesHaveSameMessageAndThrowable() {
        IOException ex = new IOException("disk full");
        Cause a = Cause.of("failed", ex);
        Cause b = Cause.of("failed", ex);

        assertThat(a).isEqualTo(b);
        assertThat(a.hashCode()).isEqualTo(b.hashCode());
    }

    @Test
    void shouldNotBeEqualWhenExceptionalCausesHaveDifferentThrowables() {
        Cause a = Cause.of("failed", new IOException("disk full"));
        Cause b = Cause.of("failed", new IOException("disk full"));

        // Different throwable instances — identity comparison
        assertThat(a).isNotEqualTo(b);
    }

    // --- Task 5.7: toString produces meaningful output ---

    @Test
    void shouldProduceMeaningfulToStringForSimpleCause() {
        Cause cause = Cause.of("something broke");

        assertThat(cause.toString()).contains("something broke");
    }

    @Test
    void shouldProduceMeaningfulToStringForExceptionalCause() {
        IOException ex = new IOException("disk full");
        Cause cause = Cause.of("write failed", ex);

        assertThat(cause.toString()).contains("write failed");
        assertThat(cause.toString()).contains("disk full");
    }

    // --- Task 5.8: Custom sealed hierarchy compiles and pattern-matches ---

    sealed interface TestError extends Cause {
        record NotFound(String message) implements TestError {}
        record Forbidden(String message, String reason) implements TestError {}
    }

    @Test
    void shouldSupportCustomSealedHierarchyAndPatternMatching() {
        TestError notFound = new TestError.NotFound("item 42");
        TestError forbidden = new TestError.Forbidden("access denied", "admin only");

        assertThat(notFound.message()).isEqualTo("item 42");
        assertThat(forbidden.message()).isEqualTo("access denied");

        // Verify pattern matching works via instanceof
        assertThat(notFound).isInstanceOf(TestError.NotFound.class);
        assertThat(forbidden).isInstanceOf(TestError.Forbidden.class);

        // Both are Cause instances
        assertThat((Cause) notFound).isInstanceOf(Cause.class);
        assertThat((Cause) forbidden).isInstanceOf(Cause.class);
    }

    // --- Task 5.9: Null rejection ---

    @Test
    void shouldThrowNpeWhenCalledWithNullString() {
        assertThatThrownBy(() -> Cause.of((String) null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldThrowNpeWhenCalledWithNullThrowable() {
        assertThatThrownBy(() -> Cause.of((Throwable) null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldThrowNpeWhenCalledWithNullMessageAndThrowable() {
        assertThatThrownBy(() -> Cause.of(null, new IOException()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldThrowNpeWhenCalledWithMessageAndNullThrowable() {
        assertThatThrownBy(() -> Cause.of("msg", null))
                .isInstanceOf(NullPointerException.class);
    }

    // --- Task 5.10: Serialization round-trip ---

    @Test
    void shouldSerializeAndDeserializeSimpleCause() throws Exception {
        Cause original = Cause.of("serialized error");
        Cause deserialized = serializationRoundTrip(original);

        assertThat(deserialized).isEqualTo(original);
        assertThat(deserialized.message()).isEqualTo("serialized error");
    }

    @Test
    void shouldSerializeAndDeserializeExceptionalCause() throws Exception {
        IOException ex = new IOException("disk full");
        Cause original = Cause.of("write failed", ex);
        Cause deserialized = serializationRoundTrip(original);

        assertThat(deserialized).isInstanceOf(ExceptionalCause.class);
        assertThat(deserialized.message()).isEqualTo("write failed");
        ExceptionalCause deserializedExc = (ExceptionalCause) deserialized;
        assertThat(deserializedExc.throwable()).isInstanceOf(IOException.class);
        assertThat(deserializedExc.throwable().getMessage()).isEqualTo("disk full");
    }

    // --- Task 5.11: toException() bridge ---

    @Test
    void shouldReturnCauseExceptionWhenCallingToExceptionOnSimpleCause() {
        Cause cause = Cause.of("bridge error");

        CauseException ex = cause.toException();

        assertThat(ex).isInstanceOf(CauseException.class);
        assertThat(ex.getMessage()).isEqualTo("bridge error");
        assertThat(ex.cause()).isSameAs(cause);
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
