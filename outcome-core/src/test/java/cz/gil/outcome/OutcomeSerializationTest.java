package cz.gil.outcome;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.NotSerializableException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// --- Task 2.5: Java serialization round-trip tests ---
class OutcomeSerializationTest {

    // Custom serializable Cause for AC3
    record TestCause(String code) implements Cause {
        private static final long serialVersionUID = 1L;

        @Override
        public String message() {
            return "test:" + code;
        }
    }

    @Test
    void shouldPreserveSuccessWhenValueIsSerializable() throws Exception {
        Outcome<String> original = Outcome.success("hello");
        Outcome<String> restored = serializeDeserialize(original);
        assertThat(restored).isEqualTo(original);
    }

    @Test
    void shouldPreserveSuccessIntegerWhenValueIsSerializable() throws Exception {
        Outcome<Integer> original = Outcome.success(42);
        Outcome<Integer> restored = serializeDeserialize(original);
        assertThat(restored).isEqualTo(original);
    }

    @Test
    void shouldPreserveSuccessNullWhenValueIsNull() throws Exception {
        Outcome<String> original = Outcome.success(null);
        Outcome<String> restored = serializeDeserialize(original);
        assertThat(restored).isEqualTo(original);
        assertThat(restored.get()).isNull();
    }

    @Test
    void shouldPreserveFailureWithSimpleCauseWhenCauseIsBuiltIn() throws Exception {
        Outcome<String> original = Outcome.failure(Cause.of("error message"));
        Outcome<String> restored = serializeDeserialize(original);
        assertThat(restored).isEqualTo(original);
    }

    @Test
    void shouldPreserveFailureWithExceptionalCauseWhenCauseIsBuiltIn() throws Exception {
        Exception ex = new Exception("test exception");
        Outcome<String> original = Outcome.failure(Cause.of(ex));
        Outcome<String> restored = serializeDeserialize(original);
        // Throwable uses identity equality, so we verify fields are preserved rather than using isEqualTo
        assertThat(restored.isFailure()).isTrue();
        Cause restoredCause = ((Outcome.Failure<String>) restored).cause();
        assertThat(restoredCause).isInstanceOf(Cause.ExceptionalCause.class);
        assertThat(restoredCause.message()).isEqualTo("test exception");
        assertThat(((Cause.ExceptionalCause) restoredCause).throwable().getMessage()).isEqualTo("test exception");
    }

    @Test
    void shouldPreserveFailureWithCustomCauseWhenCauseImplementsSerializable() throws Exception {
        TestCause cause = new TestCause("E001");
        Outcome<String> original = Outcome.failure(cause);
        Outcome<String> restored = serializeDeserialize(original);
        assertThat(restored).isEqualTo(original);
        assertThat(((Outcome.Failure<String>) restored).cause()).isInstanceOf(TestCause.class);
        assertThat(((Outcome.Failure<String>) restored).cause().message()).isEqualTo("test:E001");
    }

    @Test
    void shouldThrowNotSerializableExceptionWhenValueIsNotSerializable() {
        Outcome<Object> nonSerializable = Outcome.success(new Object());
        assertThatThrownBy(() -> serializeDeserialize(nonSerializable))
                .isInstanceOf(NotSerializableException.class);
    }

    @SuppressWarnings("unchecked")
    private static <T> T serializeDeserialize(T obj) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ObjectOutputStream oos = new ObjectOutputStream(baos)) {
            oos.writeObject(obj);
        }
        byte[] bytes = baos.toByteArray();
        try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
            return (T) ois.readObject();
        }
    }
}
