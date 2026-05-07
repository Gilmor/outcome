package cz.gil.outcome;

import java.io.*;

import io.vavr.collection.Seq;
import io.vavr.collection.Vector;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CompositeCauseTest {

    // --- 3.2: Cause.all(c1, c2, c3) creates CompositeCause with 3 causes ---

    @Test
    void shouldCreateCompositeCauseWhenCalledWithMultipleCauses() {
        Cause c1 = Cause.of("error1");
        Cause c2 = Cause.of("error2");
        Cause c3 = Cause.of("error3");

        Cause result = Cause.all(c1, c2, c3);

        assertThat(result).isInstanceOf(CompositeCause.class);
        CompositeCause composite = (CompositeCause) result;
        assertThat(composite.causes()).hasSize(3);
        assertThat(composite.causes()).containsExactly(c1, c2, c3);
    }

    // --- 3.3: filter(Class) returns only matching types from mixed causes ---

    @Test
    void shouldFilterByTypeWhenCausesAreMixed() {
        Cause simple = Cause.of("text error");
        Cause exceptional = Cause.of(new RuntimeException("runtime error"));

        CompositeCause composite = (CompositeCause) Cause.all(simple, exceptional);

        Seq<Cause.ExceptionalCause> exceptions = composite.filter(Cause.ExceptionalCause.class);
        assertThat(exceptions).hasSize(1);
        assertThat(exceptions.head().message()).isEqualTo("runtime error");

        Seq<Cause.SimpleCause> simples = composite.filter(Cause.SimpleCause.class);
        assertThat(simples).hasSize(1);
        assertThat(simples.head().message()).isEqualTo("text error");
    }

    // --- 3.4: Nested CompositeCause flattening ---

    @Test
    void shouldFlattenNestedCompositeCauseWhenConstructed() {
        Cause c1 = Cause.of("a");
        Cause c2 = Cause.of("b");
        Cause c3 = Cause.of("c");

        Cause inner = Cause.all(c2, c3);
        Cause result = Cause.all(c1, inner);

        assertThat(result).isInstanceOf(CompositeCause.class);
        CompositeCause composite = (CompositeCause) result;
        assertThat(composite.causes()).hasSize(3);
        assertThat(composite.causes()).containsExactly(c1, c2, c3);
    }

    @Test
    void shouldFlattenDeeplyNestedCompositeCausesWhenConstructed() {
        Cause c1 = Cause.of("a");
        Cause c2 = Cause.of("b");
        Cause c3 = Cause.of("c");
        Cause c4 = Cause.of("d");

        Cause inner1 = Cause.all(c3, c4);
        Cause inner2 = Cause.all(c2, inner1);
        Cause result = Cause.all(c1, inner2);

        assertThat(result).isInstanceOf(CompositeCause.class);
        CompositeCause composite = (CompositeCause) result;
        assertThat(composite.causes()).hasSize(4);
        assertThat(composite.causes()).containsExactly(c1, c2, c3, c4);
    }

    // --- 3.5: Single-element unwrap ---

    @Test
    void shouldReturnSingleCauseDirectlyWhenCalledWithOneCause() {
        Cause single = Cause.of("only one");

        Cause result = Cause.all(single);

        assertThat(result).isSameAs(single);
        assertThat(result).isNotInstanceOf(CompositeCause.class);
    }

    @Test
    void shouldUnwrapToSingleCauseWhenCompositeFlattenedToOne() {
        Cause single = Cause.of("only");
        Cause wrapped = Cause.all(single);
        // wrapped is single itself; wrapping again should still unwrap
        Cause result = Cause.all(wrapped);

        assertThat(result).isSameAs(single);
    }

    // --- 3.6: Lazy message construction ---

    @Test
    void shouldConstructMessageLazilyWhenMessageCalledLater() {
        Cause c1 = Cause.of("first");
        Cause c2 = Cause.of("second");
        Cause c3 = Cause.of("third");

        CompositeCause composite = (CompositeCause) Cause.all(c1, c2, c3);

        // Message should be correct when called
        assertThat(composite.message()).isEqualTo("first; second; third");
        // Calling again returns same cached result
        assertThat(composite.message()).isEqualTo("first; second; third");
    }

    @Test
    void shouldCacheMessageWhenCalledMultipleTimes() {
        Cause c1 = Cause.of("a");
        Cause c2 = Cause.of("b");

        CompositeCause composite = (CompositeCause) Cause.all(c1, c2);

        String first = composite.message();
        String second = composite.message();
        assertThat(first).isSameAs(second);
    }

    // --- 3.7: Empty input rejection ---

    @Test
    void shouldThrowIllegalArgumentExceptionWhenCalledWithEmptyIterable() {
        assertThatThrownBy(() -> Cause.all(Vector.empty()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be empty");
    }

    // --- 3.8: equals(), hashCode(), toString() ---

    @Test
    void shouldBeEqualWhenCompositeCausesHaveSameCauses() {
        Cause c1 = Cause.of("a");
        Cause c2 = Cause.of("b");

        CompositeCause a = (CompositeCause) Cause.all(c1, c2);
        CompositeCause b = (CompositeCause) Cause.all(c1, c2);

        assertThat(a).isEqualTo(b);
        assertThat(a.hashCode()).isEqualTo(b.hashCode());
    }

    @Test
    void shouldNotBeEqualWhenCompositeCausesHaveDifferentCauses() {
        CompositeCause a = (CompositeCause) Cause.all(Cause.of("a"), Cause.of("b"));
        CompositeCause b = (CompositeCause) Cause.all(Cause.of("a"), Cause.of("c"));

        assertThat(a).isNotEqualTo(b);
    }

    @Test
    void shouldNotBeEqualWhenComparedWithNonCompositeCause() {
        CompositeCause composite = (CompositeCause) Cause.all(Cause.of("a"), Cause.of("b"));

        assertThat(composite).isNotEqualTo(Cause.of("a"));
        assertThat(composite).isNotEqualTo(null);
        assertThat(composite).isNotEqualTo("not a cause");
    }

    @Test
    void shouldProduceMeaningfulToString() {
        Cause c1 = Cause.of("error1");
        Cause c2 = Cause.of("error2");

        CompositeCause composite = (CompositeCause) Cause.all(c1, c2);

        assertThat(composite.toString()).contains("CompositeCause");
        assertThat(composite.toString()).contains("error1");
        assertThat(composite.toString()).contains("error2");
    }

    // --- 3.9: Serialization round-trip ---

    @Test
    void shouldSerializeAndDeserializeCompositeCause() throws Exception {
        Cause c1 = Cause.of("first");
        Cause c2 = Cause.of("second");

        CompositeCause original = (CompositeCause) Cause.all(c1, c2);
        CompositeCause deserialized = serializationRoundTrip(original);

        assertThat(deserialized).isEqualTo(original);
        assertThat(deserialized.message()).isEqualTo("first; second");
        assertThat(deserialized.causes()).hasSize(2);
    }

    // --- 3.10: Filter with custom sealed Cause hierarchy ---

    sealed interface TestError extends Cause {
        record ValidationError(String message) implements TestError, Serializable {}
        record NetworkError(String message) implements TestError, Serializable {}
    }

    @Test
    void shouldFilterCustomSealedHierarchyTypes() {
        Cause validation = new TestError.ValidationError("field required");
        Cause network = new TestError.NetworkError("host unreachable");
        Cause simple = Cause.of("generic error");

        CompositeCause composite = (CompositeCause) Cause.all(validation, network, simple);

        Seq<TestError.ValidationError> validationErrors = composite.filter(TestError.ValidationError.class);
        assertThat(validationErrors).hasSize(1);
        assertThat(validationErrors.head().message()).isEqualTo("field required");

        Seq<TestError.NetworkError> networkErrors = composite.filter(TestError.NetworkError.class);
        assertThat(networkErrors).hasSize(1);
        assertThat(networkErrors.head().message()).isEqualTo("host unreachable");

        Seq<TestError> allTestErrors = composite.filter(TestError.class);
        assertThat(allTestErrors).hasSize(2);
    }

    @Test
    void shouldReturnEmptySeqWhenFilterMatchesNothing() {
        CompositeCause composite = (CompositeCause) Cause.all(Cause.of("a"), Cause.of("b"));

        Seq<Cause.ExceptionalCause> result = composite.filter(Cause.ExceptionalCause.class);
        assertThat(result).isEmpty();
    }

    // --- Iterable overload tests ---

    @Test
    void shouldCreateCompositeCauseFromIterable() {
        Cause c1 = Cause.of("a");
        Cause c2 = Cause.of("b");

        Cause result = Cause.all(Vector.of(c1, c2));

        assertThat(result).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) result).causes()).containsExactly(c1, c2);
    }

    @Test
    void shouldUnwrapSingleElementFromIterable() {
        Cause single = Cause.of("only");

        Cause result = Cause.all(Vector.of(single));

        assertThat(result).isSameAs(single);
    }

    @Test
    void shouldThrowNpeWhenIterableIsNull() {
        assertThatThrownBy(() -> Cause.all((Iterable<Cause>) null))
                .isInstanceOf(NullPointerException.class);
    }

    // --- Helper ---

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
