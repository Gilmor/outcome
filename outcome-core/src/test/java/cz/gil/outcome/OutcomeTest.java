package cz.gil.outcome;

import java.io.IOException;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;

import io.vavr.control.Either;
import io.vavr.control.Option;
import io.vavr.control.Try;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import cz.gil.outcome.Outcome.Failure;
import cz.gil.outcome.Outcome.Success;

class OutcomeTest {

    // --- Task 3.1: Test success() factory — value retrieval, isSuccess/isFailure, null value ---

    @Test
    void shouldReturnSuccessWhenCalledWithValue() {
        Outcome<String> outcome = Outcome.success("hello");

        assertThat(outcome).isInstanceOf(Success.class);
        assertThat(outcome.isSuccess()).isTrue();
        assertThat(outcome.isFailure()).isFalse();
        assertThat(outcome.get()).isEqualTo("hello");
    }

    @Test
    void shouldReturnSuccessWithIntegerValue() {
        Outcome<Integer> outcome = Outcome.success(42);

        assertThat(outcome.isSuccess()).isTrue();
        assertThat(outcome.get()).isEqualTo(42);
    }

    @Test
    void shouldAcceptNullValueWhenCreatingSuccess() {
        Outcome<String> outcome = Outcome.success(null);

        assertThat(outcome).isInstanceOf(Success.class);
        assertThat(outcome.isSuccess()).isTrue();
        assertThat(outcome.isFailure()).isFalse();
        assertThat(outcome.get()).isNull();
    }

    // --- Task 3.2: Test failure() factory — cause retrieval, isSuccess/isFailure, null rejection ---

    @Test
    void shouldReturnFailureWhenCalledWithCause() {
        Cause cause = Cause.of("something went wrong");
        Outcome<String> outcome = Outcome.failure(cause);

        assertThat(outcome).isInstanceOf(Failure.class);
        assertThat(outcome.isFailure()).isTrue();
        assertThat(outcome.isSuccess()).isFalse();
        assertThat(((Failure<String>) outcome).cause()).isSameAs(cause);
    }

    @Test
    void shouldReturnFailureWithExceptionalCause() {
        IOException ex = new IOException("disk full");
        Cause cause = Cause.of(ex);
        Outcome<String> outcome = Outcome.failure(cause);

        assertThat(outcome.isFailure()).isTrue();
        assertThat(((Failure<String>) outcome).cause()).isSameAs(cause);
    }

    @Test
    void shouldRejectNullCauseWhenCreatingFailure() {
        assertThatThrownBy(() -> Outcome.failure(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("cause must not be null");
    }

    @Test
    void shouldRejectNullCauseInFailureRecordConstructor() {
        assertThatThrownBy(() -> new Failure<String>(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("cause must not be null");
    }

    // --- Task 3.3: Test of() — successful supplier, throwing supplier (Exception + Error), null supplier rejection ---

    @Test
    void shouldReturnSuccessWhenSupplierCompletesNormally() {
        Outcome<String> outcome = Outcome.of(() -> "hello");

        assertThat(outcome).isInstanceOf(Success.class);
        assertThat(outcome.isSuccess()).isTrue();
        assertThat(outcome.get()).isEqualTo("hello");
    }

    @Test
    void shouldReturnSuccessWithNullWhenSupplierReturnsNull() {
        Outcome<String> outcome = Outcome.of(() -> null);

        assertThat(outcome).isInstanceOf(Success.class);
        assertThat(outcome.get()).isNull();
    }

    @Test
    void shouldCaptureExceptionWhenSupplierThrowsException() {
        RuntimeException ex = new RuntimeException("boom");
        Outcome<String> outcome = Outcome.of(() -> { throw ex; });

        assertThat(outcome).isInstanceOf(Failure.class);
        assertThat(outcome.isFailure()).isTrue();
        Cause cause = ((Failure<String>) outcome).cause();
        assertThat(cause).isInstanceOf(Cause.ExceptionalCause.class);
        assertThat(((Cause.ExceptionalCause) cause).throwable()).isSameAs(ex);
    }

    @Test
    void shouldCaptureCheckedExceptionWhenSupplierThrows() {
        IOException ex = new IOException("file not found");
        Outcome<String> outcome = Outcome.of(() -> { throw ex; });

        assertThat(outcome).isInstanceOf(Failure.class);
        Cause cause = ((Failure<String>) outcome).cause();
        assertThat(((Cause.ExceptionalCause) cause).throwable()).isSameAs(ex);
    }

    @Test
    void shouldCaptureNonFatalErrorWhenSupplierThrowsError() {
        AssertionError error = new AssertionError("assertion failed");
        Outcome<String> outcome = Outcome.of(() -> { throw error; });

        assertThat(outcome).isInstanceOf(Failure.class);
        assertThat(outcome.isFailure()).isTrue();
        Cause cause = ((Failure<String>) outcome).cause();
        assertThat(cause).isInstanceOf(Cause.ExceptionalCause.class);
        assertThat(((Cause.ExceptionalCause) cause).throwable()).isSameAs(error);
    }

    @Test
    void shouldRethrowInterruptedExceptionWhenSupplierThrows() {
        InterruptedException ex = new InterruptedException("interrupted");

        assertThatThrownBy(() -> Outcome.of(() -> { throw ex; }))
                .isSameAs(ex);
    }

    @Test
    void shouldRethrowStackOverflowErrorWhenSupplierThrows() {
        StackOverflowError error = new StackOverflowError("stack overflow");

        assertThatThrownBy(() -> Outcome.of(() -> { throw error; }))
                .isSameAs(error);
    }

    @Test
    void shouldRethrowOutOfMemoryErrorWhenSupplierThrows() {
        OutOfMemoryError error = new OutOfMemoryError("out of memory");

        assertThatThrownBy(() -> Outcome.of(() -> { throw error; }))
                .isSameAs(error);
    }

    @Test
    void shouldRejectNullSupplierWhenCallingOf() {
        assertThatThrownBy(() -> Outcome.of(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("supplier must not be null");
    }

    // --- Task 3.4: Test pattern matching — instanceof Success, instanceof Failure with deconstruction ---

    @Test
    void shouldMatchSuccessWithInstanceofPatternMatching() {
        Outcome<String> outcome = Outcome.success("test");

        assertThat(outcome instanceof Success<String> s && s.value().equals("test")).isTrue();
        assertThat(outcome instanceof Failure<String>).isFalse();
    }

    @Test
    void shouldMatchFailureWithInstanceofPatternMatching() {
        Cause cause = Cause.of("error");
        Outcome<String> outcome = Outcome.failure(cause);

        assertThat(outcome instanceof Failure<String> f && f.cause() == cause).isTrue();
        assertThat(outcome instanceof Success<String>).isFalse();
    }

    @Test
    void shouldDeconstructSuccessValueViaPatternMatching() {
        Outcome<Integer> outcome = Outcome.success(42);
        String result;

        if (outcome instanceof Success<Integer> s) {
            result = "value=" + s.value();
        } else {
            result = "failure";
        }

        assertThat(result).isEqualTo("value=42");
    }

    @Test
    void shouldDeconstructFailureCauseViaPatternMatching() {
        Cause cause = Cause.of("not found");
        Outcome<Integer> outcome = Outcome.failure(cause);
        String result;

        if (outcome instanceof Failure<Integer> f) {
            result = "cause=" + f.cause().message();
        } else {
            result = "success";
        }

        assertThat(result).isEqualTo("cause=not found");
    }

    // --- Task 3.5: Test get() — success returns value, failure throws NoSuchElementException ---

    @Test
    void shouldReturnValueWhenGetCalledOnSuccess() {
        Outcome<String> outcome = Outcome.success("hello");

        assertThat(outcome.get()).isEqualTo("hello");
    }

    @Test
    void shouldReturnNullWhenGetCalledOnNullSuccess() {
        Outcome<String> outcome = Outcome.success(null);

        assertThat(outcome.get()).isNull();
    }

    @Test
    void shouldThrowNoSuchElementExceptionWhenGetCalledOnFailure() {
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(outcome::get)
                .isInstanceOf(NoSuchElementException.class)
                .hasMessageContaining("get() on Failure")
                .hasMessageContaining("error");
    }

    // --- Task 3.6: Test narrow() — covariant cast preserves identity ---

    @Test
    void shouldPreserveIdentityWhenNarrowingSuccess() {
        Outcome<Integer> original = Outcome.success(42);
        Outcome<Number> narrowed = Outcome.narrow(original);

        assertThat(narrowed).isSameAs(original);
        assertThat(narrowed.get()).isEqualTo(42);
    }

    @Test
    void shouldPreserveIdentityWhenNarrowingFailure() {
        Outcome<Integer> original = Outcome.failure(Cause.of("error"));
        Outcome<Number> narrowed = Outcome.narrow(original);

        assertThat(narrowed).isSameAs(original);
    }

    @Test
    void shouldRejectNullWhenNarrowing() {
        assertThatThrownBy(() -> Outcome.narrow(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("outcome must not be null");
    }

    // --- Task 3.7: Test record semantics — equals, hashCode, toString for both Success and Failure ---

    @Test
    void shouldHaveValueBasedEqualityForSuccess() {
        Outcome<String> a = Outcome.success("hello");
        Outcome<String> b = Outcome.success("hello");
        Outcome<String> c = Outcome.success("world");

        assertThat(a).isEqualTo(b);
        assertThat(a).hasSameHashCodeAs(b);
        assertThat(a).isNotEqualTo(c);
    }

    @Test
    void shouldHaveValueBasedEqualityForNullSuccess() {
        Outcome<String> a = Outcome.success(null);
        Outcome<String> b = Outcome.success(null);

        assertThat(a).isEqualTo(b);
        assertThat(a).hasSameHashCodeAs(b);
    }

    @Test
    void shouldHaveValueBasedEqualityForFailure() {
        Cause causeA = Cause.of("error");
        Cause causeB = Cause.of("error");
        Cause causeC = Cause.of("other");

        Outcome<String> a = Outcome.failure(causeA);
        Outcome<String> b = Outcome.failure(causeB);
        Outcome<String> c = Outcome.failure(causeC);

        assertThat(a).isEqualTo(b);
        assertThat(a).hasSameHashCodeAs(b);
        assertThat(a).isNotEqualTo(c);
    }

    @Test
    void shouldNotBeEqualBetweenSuccessAndFailure() {
        Outcome<String> success = Outcome.success("hello");
        Outcome<String> failure = Outcome.failure(Cause.of("error"));

        assertThat(success).isNotEqualTo(failure);
        assertThat(failure).isNotEqualTo(success);
    }

    @Test
    void shouldHaveReadableToStringForSuccess() {
        Outcome<String> outcome = Outcome.success("hello");

        assertThat(outcome.toString()).contains("Success");
        assertThat(outcome.toString()).contains("hello");
    }

    @Test
    void shouldHaveReadableToStringForFailure() {
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        assertThat(outcome.toString()).contains("Failure");
    }

    // --- Task 7.1: Test map — success transformation, null return, failure short-circuit, exception capture, fatal rethrow ---

    @Test
    void shouldTransformValueWhenMappingSuccess() {
        Outcome<String> outcome = Outcome.success("hello");

        Outcome.CheckedFunction<String, Integer> mapper = String::length;
        Outcome<Integer> mapped = outcome.map(mapper);

        assertThat(mapped).isInstanceOf(Success.class);
        assertThat(mapped.get()).isEqualTo(5);
    }

    @Test
    void shouldWrapNullWhenMapperReturnsNull() {
        Outcome<String> outcome = Outcome.success("hello");

        Outcome.CheckedFunction<String, Object> mapper = v -> null;
        Outcome<Object> mapped = outcome.map(mapper);

        assertThat(mapped).isInstanceOf(Success.class);
        assertThat(mapped.get()).isNull();
    }

    @Test
    void shouldShortCircuitWhenMappingFailure() {
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));
        AtomicBoolean mapperCalled = new AtomicBoolean(false);

        Outcome.CheckedFunction<String, Integer> mapper = v -> {
            mapperCalled.set(true);
            return v.length();
        };
        Outcome<Integer> mapped = outcome.map(mapper);

        assertThat(mapped).isInstanceOf(Failure.class);
        assertThat(mapped).isSameAs(outcome);
        assertThat(mapperCalled).isFalse();
    }

    @Test
    void shouldCaptureExceptionWhenMapperThrows() {
        RuntimeException ex = new RuntimeException("mapper failed");
        Outcome<String> outcome = Outcome.success("hello");

        Outcome.CheckedFunction<String, Integer> mapper = v -> { throw ex; };
        Outcome<Integer> mapped = outcome.map(mapper);

        assertThat(mapped).isInstanceOf(Failure.class);
        Cause cause = ((Failure<Integer>) mapped).cause();
        assertThat(cause).isInstanceOf(Cause.ExceptionalCause.class);
        assertThat(((Cause.ExceptionalCause) cause).throwable()).isSameAs(ex);
    }

    @Test
    void shouldCaptureNonExceptionThrowableWhenMapperThrowsError() {
        AssertionError error = new AssertionError("assertion failed");
        Outcome<String> outcome = Outcome.success("hello");

        Outcome<String> result = outcome.map((Outcome.CheckedFunction<String, String>) v -> { throw error; });

        assertThat(result).isInstanceOf(Failure.class);
        Cause cause = ((Failure<String>) result).cause();
        assertThat(cause).isInstanceOf(Cause.ExceptionalCause.class);
        assertThat(((Cause.ExceptionalCause) cause).throwable()).isSameAs(error);
    }

    @Test
    void shouldRethrowFatalWhenMapperThrowsInterruptedException() {
        InterruptedException ex = new InterruptedException("interrupted");
        Outcome<String> outcome = Outcome.success("hello");

        Outcome.CheckedFunction<String, String> mapper = v -> { throw ex; };
        assertThatThrownBy(() -> outcome.map(mapper))
                .isSameAs(ex);
    }

    @Test
    void shouldRejectNullMapperWhenCallingMap() {
        Outcome<String> success = Outcome.success("hello");
        Outcome<String> failure = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> success.map((Outcome.CheckedFunction<String, String>) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("mapper must not be null");
        assertThatThrownBy(() -> failure.map((Outcome.CheckedFunction<String, String>) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("mapper must not be null");
    }

    // --- Task 7.2: Test flatMap — success chaining, failure short-circuit, exception capture, fatal rethrow ---

    @Test
    void shouldChainSuccessWhenFlatMappingSuccess() {
        Outcome<String> outcome = Outcome.success("42");

        Outcome<Integer> flatMapped = outcome.flatMap(v -> Outcome.success(Integer.parseInt(v)));

        assertThat(flatMapped).isInstanceOf(Success.class);
        assertThat(flatMapped.get()).isEqualTo(42);
    }

    @Test
    void shouldReturnFailureWhenFlatMapperReturnsFailure() {
        Outcome<String> outcome = Outcome.success("hello");

        Outcome<Integer> flatMapped = outcome.flatMap(v -> Outcome.failure(Cause.of("converted")));

        assertThat(flatMapped).isInstanceOf(Failure.class);
        assertThat(((Failure<Integer>) flatMapped).cause().message()).isEqualTo("converted");
    }

    @Test
    void shouldShortCircuitWhenFlatMappingFailure() {
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));
        AtomicBoolean mapperCalled = new AtomicBoolean(false);

        Outcome<Integer> flatMapped = outcome.flatMap(v -> {
            mapperCalled.set(true);
            return Outcome.success(v.length());
        });

        assertThat(flatMapped).isInstanceOf(Failure.class);
        assertThat(flatMapped).isSameAs(outcome);
        assertThat(mapperCalled).isFalse();
    }

    @Test
    void shouldCaptureExceptionWhenFlatMapperThrows() {
        RuntimeException ex = new RuntimeException("flatMapper failed");
        Outcome<String> outcome = Outcome.success("hello");

        Outcome<Integer> flatMapped = outcome.flatMap(v -> { throw ex; });

        assertThat(flatMapped).isInstanceOf(Failure.class);
        Cause cause = ((Failure<Integer>) flatMapped).cause();
        assertThat(((Cause.ExceptionalCause) cause).throwable()).isSameAs(ex);
    }

    @Test
    void shouldCaptureNonExceptionThrowableWhenFlatMapperThrowsError() {
        AssertionError error = new AssertionError("assertion failed");
        Outcome<String> outcome = Outcome.success("hello");

        Outcome<String> result = outcome.flatMap((Outcome.CheckedFunction<String, Outcome<String>>) v -> { throw error; });

        assertThat(result).isInstanceOf(Failure.class);
        Cause cause = ((Failure<String>) result).cause();
        assertThat(cause).isInstanceOf(Cause.ExceptionalCause.class);
        assertThat(((Cause.ExceptionalCause) cause).throwable()).isSameAs(error);
    }

    @Test
    void shouldRethrowFatalWhenFlatMapperThrowsInterruptedException() {
        InterruptedException ex = new InterruptedException("interrupted");
        Outcome<String> outcome = Outcome.success("hello");

        assertThatThrownBy(() -> outcome.flatMap(v -> { throw ex; }))
                .isSameAs(ex);
    }

    @Test
    void shouldRejectNullMapperWhenCallingFlatMap() {
        Outcome<String> success = Outcome.success("hello");
        Outcome<String> failure = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> success.flatMap(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("mapper must not be null");
        assertThatThrownBy(() -> failure.flatMap(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("mapper must not be null");
    }

    // --- Task 7.3: Test mapCause — failure cause transformation, success short-circuit, exception capture ---

    @Test
    void shouldTransformCauseWhenMappingCauseOnFailure() {
        Outcome<String> outcome = Outcome.failure(Cause.of("not found"));

        Outcome<String> mapped = outcome.mapCause(c -> Cause.of("wrapped: " + c.message()));

        assertThat(mapped).isInstanceOf(Failure.class);
        assertThat(((Failure<String>) mapped).cause().message()).isEqualTo("wrapped: not found");
    }

    @Test
    void shouldShortCircuitWhenMappingCauseOnSuccess() {
        Outcome<String> outcome = Outcome.success("hello");
        AtomicBoolean mapperCalled = new AtomicBoolean(false);

        Outcome<String> mapped = outcome.mapCause(c -> {
            mapperCalled.set(true);
            return Cause.of("ignored");
        });

        assertThat(mapped).isSameAs(outcome);
        assertThat(mapperCalled).isFalse();
    }

    @Test
    void shouldCaptureExceptionWhenMapCauseMapperThrows() {
        RuntimeException ex = new RuntimeException("mapper failed");
        Outcome<String> outcome = Outcome.failure(Cause.of("original"));

        Outcome<String> mapped = outcome.mapCause(c -> { throw ex; });

        assertThat(mapped).isInstanceOf(Failure.class);
        Cause cause = ((Failure<String>) mapped).cause();
        assertThat(((Cause.ExceptionalCause) cause).throwable()).isSameAs(ex);
    }

    @Test
    void shouldRejectNullMapperWhenCallingMapCause() {
        Outcome<String> success = Outcome.success("hello");
        Outcome<String> failure = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> success.mapCause(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("mapper must not be null");
        assertThatThrownBy(() -> failure.mapCause(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("mapper must not be null");
    }

    // --- Task 7.4: Test flatMapCause — failure chaining, success short-circuit, exception capture ---

    @Test
    void shouldReturnSuccessWhenFlatMapCauseRecovers() {
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        Outcome<String> recovered = outcome.flatMapCause(c -> Outcome.success("default"));

        assertThat(recovered).isInstanceOf(Success.class);
        assertThat(recovered.get()).isEqualTo("default");
    }

    @Test
    void shouldReturnFailureWhenFlatMapCauseReturnsFailure() {
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        Outcome<String> mapped = outcome.flatMapCause(c -> Outcome.failure(Cause.of("new error")));

        assertThat(mapped).isInstanceOf(Failure.class);
        assertThat(((Failure<String>) mapped).cause().message()).isEqualTo("new error");
    }

    @Test
    void shouldShortCircuitWhenFlatMapCauseOnSuccess() {
        Outcome<String> outcome = Outcome.success("hello");
        AtomicBoolean mapperCalled = new AtomicBoolean(false);

        Outcome<String> mapped = outcome.flatMapCause(c -> {
            mapperCalled.set(true);
            return Outcome.success("ignored");
        });

        assertThat(mapped).isSameAs(outcome);
        assertThat(mapperCalled).isFalse();
    }

    @Test
    void shouldCaptureExceptionWhenFlatMapCauseMapperThrows() {
        RuntimeException ex = new RuntimeException("mapper failed");
        Outcome<String> outcome = Outcome.failure(Cause.of("original"));

        Outcome<String> mapped = outcome.flatMapCause(c -> { throw ex; });

        assertThat(mapped).isInstanceOf(Failure.class);
        Cause cause = ((Failure<String>) mapped).cause();
        assertThat(((Cause.ExceptionalCause) cause).throwable()).isSameAs(ex);
    }

    @Test
    void shouldRejectNullMapperWhenCallingFlatMapCause() {
        Outcome<String> success = Outcome.success("hello");
        Outcome<String> failure = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> success.flatMapCause(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("mapper must not be null");
        assertThatThrownBy(() -> failure.flatMapCause(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("mapper must not be null");
    }

    // --- Task 7.5: Test filter — predicate passes, predicate fails, failure short-circuit, exception in predicate, null rejection ---

    @Test
    void shouldReturnSameSuccessWhenFilterPredicatePasses() {
        Outcome<Integer> outcome = Outcome.success(42);

        Outcome<Integer> filtered = outcome.filter(v -> v > 0, () -> Cause.of("must be positive"));

        assertThat(filtered).isSameAs(outcome);
    }

    @Test
    void shouldReturnFailureWhenFilterPredicateFails() {
        Outcome<Integer> outcome = Outcome.success(42);

        Outcome<Integer> filtered = outcome.filter(v -> v > 100, () -> Cause.of("too small"));

        assertThat(filtered).isInstanceOf(Failure.class);
        assertThat(((Failure<Integer>) filtered).cause().message()).isEqualTo("too small");
    }

    @Test
    void shouldShortCircuitWhenFilteringFailure() {
        Outcome<Integer> outcome = Outcome.failure(Cause.of("error"));
        AtomicBoolean predicateCalled = new AtomicBoolean(false);

        Outcome<Integer> filtered = outcome.filter(v -> {
            predicateCalled.set(true);
            return v > 0;
        }, () -> Cause.of("unused"));

        assertThat(filtered).isSameAs(outcome);
        assertThat(predicateCalled).isFalse();
    }

    @Test
    void shouldCaptureExceptionWhenFilterPredicateThrows() {
        RuntimeException ex = new RuntimeException("predicate failed");
        Outcome<Integer> outcome = Outcome.success(42);

        Outcome<Integer> filtered = outcome.filter(v -> { throw ex; }, () -> Cause.of("unused"));

        assertThat(filtered).isInstanceOf(Failure.class);
        Cause cause = ((Failure<Integer>) filtered).cause();
        assertThat(((Cause.ExceptionalCause) cause).throwable()).isSameAs(ex);
    }

    @Test
    void shouldRethrowFatalWhenFilterPredicateThrowsInterruptedException() {
        InterruptedException ex = new InterruptedException("interrupted");
        Outcome<Integer> outcome = Outcome.success(42);

        assertThatThrownBy(() -> outcome.filter(v -> { throw ex; }, () -> Cause.of("unused")))
                .isSameAs(ex);
    }

    // --- Review findings: boundary condition tests ---

    @Test
    void shouldCaptureNpeAsFaiureWhenFlatMapMapperReturnsNull() {
        Outcome<String> outcome = Outcome.success("hello");

        Outcome<Integer> flatMapped = outcome.flatMap(v -> null);

        assertThat(flatMapped).isInstanceOf(Failure.class);
        Cause cause = ((Failure<Integer>) flatMapped).cause();
        assertThat(cause).isInstanceOf(Cause.ExceptionalCause.class);
        assertThat(((Cause.ExceptionalCause) cause).throwable()).isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldRethrowFatalWhenMapCauseMapperThrowsInterruptedException() {
        InterruptedException ex = new InterruptedException("interrupted");
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> outcome.mapCause(c -> { throw ex; }))
                .isSameAs(ex);
    }

    @Test
    void shouldRethrowFatalWhenFlatMapCauseMapperThrowsInterruptedException() {
        InterruptedException ex = new InterruptedException("interrupted");
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> outcome.flatMapCause(c -> { throw ex; }))
                .isSameAs(ex);
    }

    @Test
    void shouldTransformNullValueWhenMappingSuccessWithNull() {
        Outcome<String> outcome = Outcome.success(null);

        Outcome.CheckedFunction<String, String> mapper = v -> "was null: " + v;
        Outcome<String> mapped = outcome.map(mapper);

        assertThat(mapped).isInstanceOf(Success.class);
        assertThat(mapped.get()).isEqualTo("was null: null");
    }

    @Test
    void shouldCaptureExceptionWhenFilterPredicateReceivesNullValue() {
        Outcome<Integer> outcome = Outcome.success(null);

        Outcome<Integer> filtered = outcome.filter(v -> v > 0, () -> Cause.of("null value"));

        assertThat(filtered).isInstanceOf(Failure.class);
        Cause cause = ((Failure<Integer>) filtered).cause();
        assertThat(cause).isInstanceOf(Cause.ExceptionalCause.class);
        assertThat(((Cause.ExceptionalCause) cause).throwable()).isInstanceOf(NullPointerException.class);
    }

    // --- Task 7.6: Test null parameter rejection for all methods ---

    @Test
    void shouldRejectNullPredicateWhenCallingFilter() {
        Outcome<Integer> success = Outcome.success(42);
        Outcome<Integer> failure = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> success.filter(null, () -> Cause.of("cause")))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("predicate must not be null");
        assertThatThrownBy(() -> failure.filter(null, () -> Cause.of("cause")))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("predicate must not be null");
    }

    @Test
    void shouldRejectNullCauseSupplierWhenCallingFilter() {
        Outcome<Integer> success = Outcome.success(42);
        Outcome<Integer> failure = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> success.filter(v -> true, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("causeSupplier must not be null");
        assertThatThrownBy(() -> failure.filter(v -> true, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("causeSupplier must not be null");
    }

    // --- Task 2.3: Side-effects, recovery, and terminal operations ---

    // ---- peek ----

    @Test
    void shouldExecuteActionWhenPeekOnSuccess() {
        Outcome<String> outcome = Outcome.success("hello");
        AtomicBoolean called = new AtomicBoolean(false);

        Outcome.CheckedConsumer<String> action = v -> {
            assertThat(v).isEqualTo("hello");
            called.set(true);
        };
        Outcome<String> result = outcome.peek(action);

        assertThat(result).isSameAs(outcome);
        assertThat(called).isTrue();
    }

    @Test
    void shouldPassNullToActionWhenPeekOnSuccessWithNullValue() {
        Outcome<String> outcome = Outcome.success(null);
        AtomicBoolean called = new AtomicBoolean(false);

        Outcome.CheckedConsumer<String> action = v -> {
            assertThat(v).isNull();
            called.set(true);
        };
        Outcome<String> result = outcome.peek(action);

        assertThat(result).isSameAs(outcome);
        assertThat(called).isTrue();
    }

    @Test
    void shouldShortCircuitWhenPeekOnFailure() {
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));
        AtomicBoolean called = new AtomicBoolean(false);

        Outcome.CheckedConsumer<String> action = v -> called.set(true);
        Outcome<String> result = outcome.peek(action);

        assertThat(result).isSameAs(outcome);
        assertThat(called).isFalse();
    }

    @Test
    void shouldCaptureExceptionWhenPeekActionThrows() {
        RuntimeException ex = new RuntimeException("action failed");
        Outcome<String> outcome = Outcome.success("hello");

        Outcome.CheckedConsumer<String> action = v -> { throw ex; };
        Outcome<String> result = outcome.peek(action);

        assertThat(result).isInstanceOf(Failure.class);
        assertThat(((Failure<String>) result).cause()).isInstanceOf(Cause.ExceptionalCause.class);
        assertThat(((Cause.ExceptionalCause) ((Failure<String>) result).cause()).throwable()).isSameAs(ex);
    }

    @Test
    void shouldRethrowFatalWhenPeekActionThrowsInterruptedException() {
        InterruptedException ex = new InterruptedException("interrupted");
        Outcome<String> outcome = Outcome.success("hello");

        Outcome.CheckedConsumer<String> action = v -> { throw ex; };
        assertThatThrownBy(() -> outcome.peek(action))
                .isSameAs(ex);
    }

    @Test
    void shouldRejectNullActionWhenCallingPeek() {
        Outcome<String> success = Outcome.success("hello");
        Outcome<String> failure = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> success.peek((Outcome.CheckedConsumer<String>) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("action must not be null");
        assertThatThrownBy(() -> failure.peek((Outcome.CheckedConsumer<String>) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("action must not be null");
    }

    // ---- peekCause ----

    @Test
    void shouldExecuteActionWhenPeekCauseOnFailure() {
        Cause cause = Cause.of("error");
        Outcome<String> outcome = Outcome.failure(cause);
        AtomicBoolean called = new AtomicBoolean(false);

        Outcome<String> result = outcome.peekCause(c -> {
            assertThat(c).isSameAs(cause);
            called.set(true);
        });

        assertThat(result).isSameAs(outcome);
        assertThat(called).isTrue();
    }

    @Test
    void shouldShortCircuitWhenPeekCauseOnSuccess() {
        Outcome<String> outcome = Outcome.success("hello");
        AtomicBoolean called = new AtomicBoolean(false);

        Outcome<String> result = outcome.peekCause(c -> called.set(true));

        assertThat(result).isSameAs(outcome);
        assertThat(called).isFalse();
    }

    @Test
    void shouldCaptureExceptionWhenPeekCauseActionThrows() {
        RuntimeException ex = new RuntimeException("action failed");
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        Outcome<String> result = outcome.peekCause(c -> { throw ex; });

        assertThat(result).isInstanceOf(Failure.class);
        assertThat(((Failure<String>) result).cause()).isInstanceOf(Cause.ExceptionalCause.class);
        assertThat(((Cause.ExceptionalCause) ((Failure<String>) result).cause()).throwable()).isSameAs(ex);
    }

    @Test
    void shouldRethrowFatalWhenPeekCauseActionThrowsInterruptedException() {
        InterruptedException ex = new InterruptedException("interrupted");
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> outcome.peekCause(c -> { throw ex; }))
                .isSameAs(ex);
    }

    @Test
    void shouldRejectNullActionWhenCallingPeekCause() {
        Outcome<String> success = Outcome.success("hello");
        Outcome<String> failure = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> success.peekCause(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("action must not be null");
        assertThatThrownBy(() -> failure.peekCause(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("action must not be null");
    }

    // ---- tap ----

    @Test
    void shouldExecuteSuccessActionWhenTapOnSuccess() {
        Outcome<String> outcome = Outcome.success("hello");
        AtomicBoolean successCalled = new AtomicBoolean(false);
        AtomicBoolean failureCalled = new AtomicBoolean(false);

        Outcome<String> result = outcome.tap(
                v -> successCalled.set(true),
                c -> failureCalled.set(true)
        );

        assertThat(result).isSameAs(outcome);
        assertThat(successCalled).isTrue();
        assertThat(failureCalled).isFalse();
    }

    @Test
    void shouldExecuteFailureActionWhenTapOnFailure() {
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));
        AtomicBoolean successCalled = new AtomicBoolean(false);
        AtomicBoolean failureCalled = new AtomicBoolean(false);

        Outcome<String> result = outcome.tap(
                v -> successCalled.set(true),
                c -> failureCalled.set(true)
        );

        assertThat(result).isSameAs(outcome);
        assertThat(successCalled).isFalse();
        assertThat(failureCalled).isTrue();
    }

    @Test
    void shouldPassNullValueToSuccessActionWhenTapOnSuccessWithNull() {
        Outcome<String> outcome = Outcome.success(null);
        AtomicBoolean called = new AtomicBoolean(false);

        Outcome<String> result = outcome.tap(
                v -> {
                    assertThat(v).isNull();
                    called.set(true);
                },
                c -> {}
        );

        assertThat(result).isSameAs(outcome);
        assertThat(called).isTrue();
    }

    @Test
    void shouldCaptureExceptionWhenTapSuccessActionThrows() {
        RuntimeException ex = new RuntimeException("action failed");
        Outcome<String> outcome = Outcome.success("hello");

        Outcome<String> result = outcome.tap(v -> { throw ex; }, c -> {});

        assertThat(result).isInstanceOf(Failure.class);
        assertThat(((Cause.ExceptionalCause) ((Failure<String>) result).cause()).throwable()).isSameAs(ex);
    }

    @Test
    void shouldCaptureExceptionWhenTapFailureActionThrows() {
        RuntimeException ex = new RuntimeException("action failed");
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        Outcome<String> result = outcome.tap(v -> {}, c -> { throw ex; });

        assertThat(result).isInstanceOf(Failure.class);
        assertThat(((Cause.ExceptionalCause) ((Failure<String>) result).cause()).throwable()).isSameAs(ex);
    }

    @Test
    void shouldRethrowFatalWhenTapSuccessActionThrowsInterruptedException() {
        InterruptedException ex = new InterruptedException("interrupted");
        Outcome<String> outcome = Outcome.success("hello");

        assertThatThrownBy(() -> outcome.tap(v -> { throw ex; }, c -> {}))
                .isSameAs(ex);
    }

    @Test
    void shouldRethrowFatalWhenTapFailureActionThrowsInterruptedException() {
        InterruptedException ex = new InterruptedException("interrupted");
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> outcome.tap(v -> {}, c -> { throw ex; }))
                .isSameAs(ex);
    }

    @Test
    void shouldRejectNullSuccessActionWhenCallingTap() {
        Outcome<String> success = Outcome.success("hello");
        Outcome<String> failure = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> success.tap(null, c -> {}))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("successAction must not be null");
        assertThatThrownBy(() -> failure.tap(null, c -> {}))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("successAction must not be null");
    }

    @Test
    void shouldRejectNullFailureActionWhenCallingTap() {
        Outcome<String> success = Outcome.success("hello");
        Outcome<String> failure = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> success.tap(v -> {}, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("failureAction must not be null");
        assertThatThrownBy(() -> failure.tap(v -> {}, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("failureAction must not be null");
    }

    // ---- recover ----

    @Test
    void shouldRecoverToSuccessWhenRecoverOnFailure() {
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        Outcome<String> recovered = outcome.recover(c -> "default");

        assertThat(recovered).isInstanceOf(Success.class);
        assertThat(recovered.get()).isEqualTo("default");
    }

    @Test
    void shouldRecoverToSuccessWithNullWhenRecoverMapperReturnsNull() {
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        Outcome<String> recovered = outcome.recover(c -> null);

        assertThat(recovered).isInstanceOf(Success.class);
        assertThat(recovered.get()).isNull();
    }

    @Test
    void shouldShortCircuitWhenRecoverOnSuccess() {
        Outcome<String> outcome = Outcome.success("hello");
        AtomicBoolean called = new AtomicBoolean(false);

        Outcome<String> result = outcome.recover(c -> {
            called.set(true);
            return "ignored";
        });

        assertThat(result).isSameAs(outcome);
        assertThat(called).isFalse();
    }

    @Test
    void shouldCaptureExceptionWhenRecoverMapperThrows() {
        RuntimeException ex = new RuntimeException("mapper failed");
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        Outcome<String> result = outcome.recover(c -> { throw ex; });

        assertThat(result).isInstanceOf(Failure.class);
        assertThat(((Cause.ExceptionalCause) ((Failure<String>) result).cause()).throwable()).isSameAs(ex);
    }

    @Test
    void shouldRethrowFatalWhenRecoverMapperThrowsInterruptedException() {
        InterruptedException ex = new InterruptedException("interrupted");
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> outcome.recover(c -> { throw ex; }))
                .isSameAs(ex);
    }

    @Test
    void shouldRejectNullMapperWhenCallingRecover() {
        Outcome<String> success = Outcome.success("hello");
        Outcome<String> failure = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> success.recover(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("mapper must not be null");
        assertThatThrownBy(() -> failure.recover(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("mapper must not be null");
    }

    // ---- recoverWith ----

    @Test
    void shouldRecoverWithSuccessWhenRecoverWithOnFailure() {
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        Outcome<String> recovered = outcome.recoverWith(c -> Outcome.success("default"));

        assertThat(recovered).isInstanceOf(Success.class);
        assertThat(recovered.get()).isEqualTo("default");
    }

    @Test
    void shouldRecoverWithFailureWhenRecoverWithMapperReturnsFailure() {
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        Outcome<String> recovered = outcome.recoverWith(c -> Outcome.failure(Cause.of("new error")));

        assertThat(recovered).isInstanceOf(Failure.class);
        assertThat(((Failure<String>) recovered).cause().message()).isEqualTo("new error");
    }

    @Test
    void shouldShortCircuitWhenRecoverWithOnSuccess() {
        Outcome<String> outcome = Outcome.success("hello");
        AtomicBoolean called = new AtomicBoolean(false);

        Outcome<String> result = outcome.recoverWith(c -> {
            called.set(true);
            return Outcome.success("ignored");
        });

        assertThat(result).isSameAs(outcome);
        assertThat(called).isFalse();
    }

    @Test
    void shouldCaptureExceptionWhenRecoverWithMapperThrows() {
        RuntimeException ex = new RuntimeException("mapper failed");
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        Outcome<String> result = outcome.recoverWith(c -> { throw ex; });

        assertThat(result).isInstanceOf(Failure.class);
        assertThat(((Cause.ExceptionalCause) ((Failure<String>) result).cause()).throwable()).isSameAs(ex);
    }

    @Test
    void shouldCaptureNpeWhenRecoverWithMapperReturnsNull() {
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        Outcome<String> result = outcome.recoverWith(c -> null);

        assertThat(result).isInstanceOf(Failure.class);
        assertThat(((Cause.ExceptionalCause) ((Failure<String>) result).cause()).throwable())
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldRethrowFatalWhenRecoverWithMapperThrowsInterruptedException() {
        InterruptedException ex = new InterruptedException("interrupted");
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> outcome.recoverWith(c -> { throw ex; }))
                .isSameAs(ex);
    }

    @Test
    void shouldRejectNullMapperWhenCallingRecoverWith() {
        Outcome<String> success = Outcome.success("hello");
        Outcome<String> failure = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> success.recoverWith(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("mapper must not be null");
        assertThatThrownBy(() -> failure.recoverWith(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("mapper must not be null");
    }

    // ---- orElse ----

    @Test
    void shouldReturnAlternativeWhenOrElseOnFailure() {
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        Outcome<String> result = outcome.orElse(() -> Outcome.success("fallback"));

        assertThat(result).isInstanceOf(Success.class);
        assertThat(result.get()).isEqualTo("fallback");
    }

    @Test
    void shouldShortCircuitWhenOrElseOnSuccess() {
        Outcome<String> outcome = Outcome.success("hello");
        AtomicBoolean called = new AtomicBoolean(false);

        Outcome<String> result = outcome.orElse(() -> {
            called.set(true);
            return Outcome.success("ignored");
        });

        assertThat(result).isSameAs(outcome);
        assertThat(called).isFalse();
    }

    @Test
    void shouldCaptureExceptionWhenOrElseSupplierThrows() {
        RuntimeException ex = new RuntimeException("supplier failed");
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        Outcome<String> result = outcome.orElse(() -> { throw ex; });

        assertThat(result).isInstanceOf(Failure.class);
        assertThat(((Cause.ExceptionalCause) ((Failure<String>) result).cause()).throwable()).isSameAs(ex);
    }

    @Test
    void shouldRethrowFatalWhenOrElseSupplierThrowsInterruptedException() {
        InterruptedException ex = new InterruptedException("interrupted");
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> outcome.orElse(() -> { throw ex; }))
                .isSameAs(ex);
    }

    @Test
    void shouldRejectNullSupplierWhenCallingOrElse() {
        Outcome<String> success = Outcome.success("hello");
        Outcome<String> failure = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> success.orElse(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("supplier must not be null");
        assertThatThrownBy(() -> failure.orElse(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("supplier must not be null");
    }

    @Test
    void shouldCaptureNpeWhenOrElseSupplierReturnsNull() {
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        Outcome<String> result = outcome.orElse(() -> null);

        assertThat(result).isInstanceOf(Failure.class);
        assertThat(((Cause.ExceptionalCause) ((Failure<String>) result).cause()).throwable())
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldReturnFailureWhenOrElseSupplierReturnsFailure() {
        Outcome<String> outcome = Outcome.failure(Cause.of("original"));

        Outcome<String> result = outcome.orElse(() -> Outcome.failure(Cause.of("still bad")));

        assertThat(result).isInstanceOf(Failure.class);
        assertThat(((Failure<String>) result).cause().message()).isEqualTo("still bad");
    }

    // ---- fold ----

    @Test
    void shouldApplySuccessMapperWhenFoldOnSuccess() {
        Outcome<String> outcome = Outcome.success("hello");

        Outcome<Integer> folded = outcome.fold(c -> -1, String::length);

        assertThat(folded).isInstanceOf(Success.class);
        assertThat(folded.get()).isEqualTo(5);
    }

    @Test
    void shouldApplyFailureMapperWhenFoldOnFailure() {
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        Outcome<Integer> folded = outcome.fold(c -> -1, String::length);

        assertThat(folded).isInstanceOf(Success.class);
        assertThat(folded.get()).isEqualTo(-1);
    }

    @Test
    void shouldWrapNullWhenFoldSuccessMapperReturnsNull() {
        Outcome<String> outcome = Outcome.success("hello");

        Outcome<Object> folded = outcome.fold(c -> null, v -> null);

        assertThat(folded).isInstanceOf(Success.class);
        assertThat(folded.get()).isNull();
    }

    @Test
    void shouldWrapNullWhenFoldFailureMapperReturnsNull() {
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        Outcome<Object> folded = outcome.fold(c -> null, v -> null);

        assertThat(folded).isInstanceOf(Success.class);
        assertThat(folded.get()).isNull();
    }

    @Test
    void shouldFoldSuccessWithNullValue() {
        Outcome<String> outcome = Outcome.success(null);

        Outcome<String> folded = outcome.fold(c -> "failure", v -> "was null: " + v);

        assertThat(folded).isInstanceOf(Success.class);
        assertThat(folded.get()).isEqualTo("was null: null");
    }

    @Test
    void shouldCaptureExceptionWhenFoldSuccessMapperThrows() {
        RuntimeException ex = new RuntimeException("mapper failed");
        Outcome<String> outcome = Outcome.success("hello");

        Outcome<Integer> folded = outcome.fold(c -> -1, v -> { throw ex; });

        assertThat(folded).isInstanceOf(Failure.class);
        assertThat(((Cause.ExceptionalCause) ((Failure<Integer>) folded).cause()).throwable()).isSameAs(ex);
    }

    @Test
    void shouldCaptureExceptionWhenFoldFailureMapperThrows() {
        RuntimeException ex = new RuntimeException("mapper failed");
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        Outcome<Integer> folded = outcome.fold(c -> { throw ex; }, String::length);

        assertThat(folded).isInstanceOf(Failure.class);
        assertThat(((Cause.ExceptionalCause) ((Failure<Integer>) folded).cause()).throwable()).isSameAs(ex);
    }

    @Test
    void shouldRethrowFatalWhenFoldSuccessMapperThrowsInterruptedException() {
        InterruptedException ex = new InterruptedException("interrupted");
        Outcome<String> outcome = Outcome.success("hello");

        assertThatThrownBy(() -> outcome.fold(c -> -1, v -> { throw ex; }))
                .isSameAs(ex);
    }

    @Test
    void shouldRethrowFatalWhenFoldFailureMapperThrowsInterruptedException() {
        InterruptedException ex = new InterruptedException("interrupted");
        Outcome<String> outcome = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> outcome.fold(c -> { throw ex; }, String::length))
                .isSameAs(ex);
    }

    @Test
    void shouldRejectNullFailureMapperWhenCallingFold() {
        Outcome<String> success = Outcome.success("hello");
        Outcome<String> failure = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> success.fold(null, v -> v))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("failureMapper must not be null");
        assertThatThrownBy(() -> failure.fold(null, v -> v))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("failureMapper must not be null");
    }

    @Test
    void shouldRejectNullSuccessMapperWhenCallingFold() {
        Outcome<String> success = Outcome.success("hello");
        Outcome<String> failure = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> success.fold(c -> "x", null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("successMapper must not be null");
        assertThatThrownBy(() -> failure.fold(c -> "x", null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("successMapper must not be null");
    }

    // --- Task 2.4: Value<T> contract and type conversions ---

    // ---- isEmpty ----

    @Test
    void shouldReturnNotEmptyWhenSuccess() {
        assertThat(Outcome.success("hello").isEmpty()).isFalse();
    }

    @Test
    void shouldReturnEmptyWhenFailure() {
        assertThat(Outcome.failure(Cause.of("error")).isEmpty()).isTrue();
    }

    @Test
    void shouldReturnNotEmptyWhenSuccessWithNull() {
        assertThat(Outcome.success(null).isEmpty()).isFalse();
    }

    // ---- isSingleValued, isAsync, isLazy, stringPrefix ----

    @Test
    void shouldReturnTrueWhenIsSingleValued() {
        assertThat(Outcome.success("x").isSingleValued()).isTrue();
        assertThat(Outcome.failure(Cause.of("e")).isSingleValued()).isTrue();
    }

    @Test
    void shouldReturnFalseWhenIsAsync() {
        assertThat(Outcome.success("x").isAsync()).isFalse();
        assertThat(Outcome.failure(Cause.of("e")).isAsync()).isFalse();
    }

    @Test
    void shouldReturnFalseWhenIsLazy() {
        assertThat(Outcome.success("x").isLazy()).isFalse();
        assertThat(Outcome.failure(Cause.of("e")).isLazy()).isFalse();
    }

    @Test
    void shouldReturnOutcomeWhenStringPrefixCalled() {
        assertThat(Outcome.success("x").stringPrefix()).isEqualTo("Outcome");
        assertThat(Outcome.failure(Cause.of("e")).stringPrefix()).isEqualTo("Outcome");
    }

    // ---- iterator ----

    @Test
    void shouldReturnSingleElementIteratorWhenSuccess() {
        io.vavr.collection.Iterator<String> it = Outcome.success("hello").iterator();
        assertThat(it.hasNext()).isTrue();
        assertThat(it.next()).isEqualTo("hello");
        assertThat(it.hasNext()).isFalse();
    }

    @Test
    void shouldReturnEmptyIteratorWhenFailure() {
        io.vavr.collection.Iterator<String> it = Outcome.<String>failure(Cause.of("e")).iterator();
        assertThat(it.hasNext()).isFalse();
    }

    @Test
    void shouldReturnSingleElementIteratorWithNullWhenSuccessNull() {
        io.vavr.collection.Iterator<String> it = Outcome.<String>success(null).iterator();
        assertThat(it.hasNext()).isTrue();
        assertThat(it.next()).isNull();
        assertThat(it.hasNext()).isFalse();
    }

    // ---- map(Function) ----

    @Test
    void shouldApplyFunctionMapperWhenSuccess() {
        Outcome<Integer> result = Outcome.success("hello").map((Function<String, Integer>) String::length);
        assertThat(result.get()).isEqualTo(5);
    }

    @Test
    void shouldShortCircuitFunctionMapperWhenFailure() {
        Outcome<String> failure = Outcome.failure(Cause.of("error"));
        Outcome<Integer> result = failure.map((Function<String, Integer>) String::length);
        assertThat(result.isFailure()).isTrue();
        assertThat(((Failure<Integer>) result).cause().message()).isEqualTo("error");
    }

    @Test
    void shouldApplyFunctionMapperWhenSuccessNull() {
        Outcome<String> result = Outcome.<String>success(null).map((Function<String, String>) v -> "mapped");
        assertThat(result.get()).isEqualTo("mapped");
    }

    @Test
    void shouldCaptureExceptionFromFunctionMapperWhenSuccess() {
        Outcome<Integer> result = Outcome.success("hello").map((Function<String, Integer>) v -> {
            throw new RuntimeException("boom");
        });
        assertThat(result.isFailure()).isTrue();
    }

    @Test
    void shouldRethrowFatalFromFunctionMapperWhenSuccess() {
        Outcome<String> success = Outcome.success("hello");
        assertThatThrownBy(() -> success.map((Function<String, String>) v -> {
            throw new OutOfMemoryError("fatal");
        })).isInstanceOf(OutOfMemoryError.class);
    }

    @Test
    void shouldThrowWhenFunctionMapperIsNull() {
        Outcome<String> success = Outcome.success("hello");
        Outcome<String> failure = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> success.map((Function<String, String>) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> failure.map((Function<String, String>) null))
                .isInstanceOf(NullPointerException.class);
    }

    // ---- peek(Consumer) ----

    @Test
    void shouldExecuteConsumerPeekWhenSuccess() {
        AtomicReference<String> ref = new AtomicReference<>();
        Outcome<String> result = Outcome.success("hello").peek((Consumer<String>) ref::set);
        assertThat(ref.get()).isEqualTo("hello");
        assertThat(result.get()).isEqualTo("hello");
    }

    @Test
    void shouldShortCircuitConsumerPeekWhenFailure() {
        AtomicBoolean called = new AtomicBoolean(false);
        Outcome<String> failure = Outcome.failure(Cause.of("error"));
        Outcome<String> result = failure.peek((Consumer<String>) v -> called.set(true));
        assertThat(called.get()).isFalse();
        assertThat(result.isFailure()).isTrue();
    }

    @Test
    void shouldExecuteConsumerPeekWithNullWhenSuccessNull() {
        AtomicReference<String> ref = new AtomicReference<>("sentinel");
        Outcome<String> result = Outcome.<String>success(null).peek((Consumer<String>) ref::set);
        assertThat(ref.get()).isNull();
        assertThat(result.isSuccess()).isTrue();
    }

    @Test
    void shouldCaptureExceptionFromConsumerPeekWhenSuccess() {
        Outcome<String> result = Outcome.success("hello").peek((Consumer<String>) v -> {
            throw new RuntimeException("boom");
        });
        assertThat(result.isFailure()).isTrue();
    }

    @Test
    void shouldRethrowFatalFromConsumerPeekWhenSuccess() {
        Outcome<String> success = Outcome.success("hello");
        assertThatThrownBy(() -> success.peek((Consumer<String>) v -> {
            throw new OutOfMemoryError("fatal");
        })).isInstanceOf(OutOfMemoryError.class);
    }

    @Test
    void shouldThrowWhenConsumerPeekActionIsNull() {
        Outcome<String> success = Outcome.success("hello");
        Outcome<String> failure = Outcome.failure(Cause.of("error"));

        assertThatThrownBy(() -> success.peek((Consumer<String>) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> failure.peek((Consumer<String>) null))
                .isInstanceOf(NullPointerException.class);
    }

    // ---- Value<T> default method tests ----

    @Test
    void shouldReturnOptionalOfValueWhenSuccessToJavaOptional() {
        Optional<String> opt = Outcome.success("hello").toJavaOptional();
        assertThat(opt).contains("hello");
    }

    @Test
    void shouldReturnEmptyOptionalWhenFailureToJavaOptional() {
        Optional<String> opt = Outcome.<String>failure(Cause.of("e")).toJavaOptional();
        assertThat(opt).isEmpty();
    }

    @Test
    void shouldReturnEmptyOptionalWhenSuccessNullToJavaOptional() {
        Optional<String> opt = Outcome.<String>success(null).toJavaOptional();
        assertThat(opt).isEmpty();
    }

    @Test
    void shouldReturnValueWhenSuccessGetOrElse() {
        assertThat(Outcome.success("hello").getOrElse("default")).isEqualTo("hello");
    }

    @Test
    void shouldReturnAlternativeWhenFailureGetOrElse() {
        assertThat(Outcome.<String>failure(Cause.of("e")).getOrElse("default")).isEqualTo("default");
    }

    @Test
    void shouldReturnValueWhenSuccessGetOrElseThrow() {
        assertThat(Outcome.success("hello").getOrElseThrow(IllegalStateException::new)).isEqualTo("hello");
    }

    @Test
    void shouldThrowWhenFailureGetOrElseThrow() {
        Outcome<String> failure = Outcome.failure(Cause.of("e"));
        assertThatThrownBy(() -> failure.getOrElseThrow(IllegalStateException::new))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldReturnValueWhenSuccessGetOrNull() {
        assertThat(Outcome.success("hello").getOrNull()).isEqualTo("hello");
    }

    @Test
    void shouldReturnNullWhenFailureGetOrNull() {
        assertThat(Outcome.<String>failure(Cause.of("e")).getOrNull()).isNull();
    }

    @Test
    void shouldReturnTrueWhenSuccessContainsMatchingValue() {
        assertThat(Outcome.success("hello").contains("hello")).isTrue();
    }

    @Test
    void shouldReturnFalseWhenSuccessContainsDifferentValue() {
        assertThat(Outcome.success("hello").contains("world")).isFalse();
    }

    @Test
    void shouldReturnFalseWhenFailureContains() {
        assertThat(Outcome.<String>failure(Cause.of("e")).contains("hello")).isFalse();
    }

    @Test
    void shouldReturnTrueWhenSuccessNullContainsNull() {
        assertThat(Outcome.success(null).contains(null)).isTrue();
    }

    @Test
    void shouldReturnTrueWhenFailureForAll() {
        assertThat(Outcome.<String>failure(Cause.of("e")).forAll(v -> false)).isTrue();
    }

    @Test
    void shouldReturnPredicateResultWhenSuccessForAll() {
        assertThat(Outcome.success("hello").forAll(v -> v.length() > 3)).isTrue();
        assertThat(Outcome.success("hi").forAll(v -> v.length() > 3)).isFalse();
    }

    @Test
    void shouldReturnFalseWhenFailureExists() {
        assertThat(Outcome.<String>failure(Cause.of("e")).exists(v -> true)).isFalse();
    }

    @Test
    void shouldReturnPredicateResultWhenSuccessExists() {
        assertThat(Outcome.success("hello").exists(v -> v.startsWith("h"))).isTrue();
        assertThat(Outcome.success("hello").exists(v -> v.startsWith("x"))).isFalse();
    }

    @Test
    void shouldExecuteForEachWhenSuccess() {
        AtomicReference<String> ref = new AtomicReference<>();
        Outcome.success("hello").forEach(ref::set);
        assertThat(ref.get()).isEqualTo("hello");
    }

    @Test
    void shouldNotExecuteForEachWhenFailure() {
        AtomicBoolean called = new AtomicBoolean(false);
        Outcome.<String>failure(Cause.of("e")).forEach(v -> called.set(true));
        assertThat(called.get()).isFalse();
    }

    // ---- toEither ----

    @Test
    void shouldReturnRightWhenSuccessToEither() {
        Either<Cause, String> either = Outcome.success("hello").toEither();
        assertThat(either.isRight()).isTrue();
        assertThat(either.get()).isEqualTo("hello");
    }

    @Test
    void shouldReturnLeftWhenFailureToEither() {
        Cause cause = Cause.of("error");
        Either<Cause, String> either = Outcome.<String>failure(cause).toEither();
        assertThat(either.isLeft()).isTrue();
        assertThat(either.getLeft()).isSameAs(cause);
    }

    @Test
    void shouldReturnRightNullWhenSuccessNullToEither() {
        Either<Cause, String> either = Outcome.<String>success(null).toEither();
        assertThat(either.isRight()).isTrue();
        assertThat(either.get()).isNull();
    }

    // ---- toTry ----

    @Test
    void shouldReturnTrySuccessWhenSuccessToTry() {
        Try<String> t = Outcome.success("hello").toTry();
        assertThat(t.isSuccess()).isTrue();
        assertThat(t.get()).isEqualTo("hello");
    }

    @Test
    void shouldReturnTryFailureWithCauseExceptionWhenFailureToTry() {
        Cause cause = Cause.of("error");
        Try<String> t = Outcome.<String>failure(cause).toTry();
        assertThat(t.isFailure()).isTrue();
        assertThat(t.getCause()).isInstanceOf(CauseException.class);
        assertThat(((CauseException) t.getCause()).cause()).isSameAs(cause);
    }

    @Test
    void shouldReturnTrySuccessNullWhenSuccessNullToTry() {
        Try<String> t = Outcome.<String>success(null).toTry();
        assertThat(t.isSuccess()).isTrue();
        assertThat(t.get()).isNull();
    }

    // ---- toOption (Value<T> default) ----

    @Test
    void shouldReturnSomeWhenSuccessToOption() {
        Option<String> opt = Outcome.success("hello").toOption();
        assertThat(opt.isDefined()).isTrue();
        assertThat(opt.get()).isEqualTo("hello");
    }

    @Test
    void shouldReturnNoneWhenFailureToOption() {
        Option<String> opt = Outcome.<String>failure(Cause.of("e")).toOption();
        assertThat(opt.isEmpty()).isTrue();
    }

    @Test
    void shouldReturnSomeNullWhenSuccessNullToOption() {
        Option<String> opt = Outcome.<String>success(null).toOption();
        assertThat(opt.isDefined()).isTrue();
        assertThat(opt.get()).isNull();
    }

    // ---- fromEither ----

    @Test
    void shouldReturnSuccessWhenFromEitherRight() {
        Outcome<String> result = Outcome.fromEither(Either.right("hello"));
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEqualTo("hello");
    }

    @Test
    void shouldReturnFailureWhenFromEitherLeft() {
        Cause cause = Cause.of("error");
        Outcome<String> result = Outcome.fromEither(Either.left(cause));
        assertThat(result.isFailure()).isTrue();
        assertThat(((Failure<String>) result).cause()).isSameAs(cause);
    }

    @Test
    void shouldRejectNullWhenFromEither() {
        assertThatThrownBy(() -> Outcome.fromEither(null))
                .isInstanceOf(NullPointerException.class);
    }

    // ---- fromTry ----

    @Test
    void shouldReturnSuccessWhenFromTrySuccess() {
        Outcome<String> result = Outcome.fromTry(Try.success("hello"));
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEqualTo("hello");
    }

    @Test
    void shouldReturnFailureWhenFromTryFailureWithCauseException() {
        Cause cause = Cause.of("original");
        Outcome<String> result = Outcome.fromTry(Try.failure(new CauseException(cause)));
        assertThat(result.isFailure()).isTrue();
        assertThat(((Failure<String>) result).cause()).isSameAs(cause);
    }

    @Test
    void shouldReturnFailureWhenFromTryFailureWithNonCauseException() {
        RuntimeException ex = new RuntimeException("boom");
        Outcome<String> result = Outcome.fromTry(Try.failure(ex));
        assertThat(result.isFailure()).isTrue();
        Cause cause = ((Failure<String>) result).cause();
        assertThat(cause).isInstanceOf(Cause.ExceptionalCause.class);
        assertThat(((Cause.ExceptionalCause) cause).throwable()).isSameAs(ex);
    }

    @Test
    void shouldRejectNullWhenFromTry() {
        assertThatThrownBy(() -> Outcome.fromTry(null))
                .isInstanceOf(NullPointerException.class);
    }

    // ---- fromOption ----

    @Test
    void shouldReturnSuccessWhenFromOptionSome() {
        Outcome<String> result = Outcome.fromOption(Option.some("hello"), () -> Cause.of("missing"));
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEqualTo("hello");
    }

    @Test
    void shouldReturnFailureWhenFromOptionNone() {
        Cause cause = Cause.of("missing");
        Outcome<String> result = Outcome.fromOption(Option.none(), () -> cause);
        assertThat(result.isFailure()).isTrue();
        assertThat(((Failure<String>) result).cause()).isSameAs(cause);
    }

    @Test
    void shouldRejectNullOptionWhenFromOption() {
        assertThatThrownBy(() -> Outcome.fromOption(null, () -> Cause.of("x")))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldRejectNullSupplierWhenFromOption() {
        assertThatThrownBy(() -> Outcome.fromOption(Option.some("x"), null))
                .isInstanceOf(NullPointerException.class);
    }

    // ---- Round-trip tests ----

    @Test
    void shouldPreserveSuccessWhenRoundTripViaEither() {
        Outcome<String> original = Outcome.success("hello");
        Outcome<String> roundTrip = Outcome.fromEither(original.toEither());
        assertThat(roundTrip).isEqualTo(original);
    }

    @Test
    void shouldPreserveFailureWhenRoundTripViaEither() {
        Outcome<String> original = Outcome.failure(Cause.of("error"));
        Outcome<String> roundTrip = Outcome.fromEither(original.toEither());
        assertThat(roundTrip).isEqualTo(original);
    }

    @Test
    void shouldPreserveSuccessWhenRoundTripViaTry() {
        Outcome<String> original = Outcome.success("hello");
        Outcome<String> roundTrip = Outcome.fromTry(original.toTry());
        assertThat(roundTrip).isEqualTo(original);
    }

    @Test
    void shouldRecoverOriginalCauseWhenRoundTripViaTry() {
        Cause originalCause = Cause.of("error");
        Outcome<String> original = Outcome.failure(originalCause);
        Outcome<String> roundTrip = Outcome.fromTry(original.toTry());
        assertThat(roundTrip.isFailure()).isTrue();
        assertThat(((Failure<String>) roundTrip).cause()).isSameAs(originalCause);
    }

    @Test
    void shouldPreserveSuccessValueWhenRoundTripViaOption() {
        Outcome<String> original = Outcome.success("hello");
        Outcome<String> roundTrip = Outcome.fromOption(original.toOption(), () -> Cause.of("fallback"));
        assertThat(roundTrip).isEqualTo(original);
    }

    @Test
    void shouldProduceNewCauseWhenRoundTripFailureViaOption() {
        Cause fallback = Cause.of("fallback");
        Outcome<String> original = Outcome.failure(Cause.of("original"));
        Outcome<String> roundTrip = Outcome.fromOption(original.toOption(), () -> fallback);
        assertThat(roundTrip.isFailure()).isTrue();
        assertThat(((Failure<String>) roundTrip).cause()).isSameAs(fallback);
    }

    // --- Monad laws ---

    @Test
    void shouldSatisfyLeftIdentityWhenFlatMappingSuccess() throws Throwable {
        // left identity: success(a).flatMap(f) == f(a)
        String a = "hello";
        Outcome.CheckedFunction<String, Outcome<Integer>> f = v -> Outcome.success(v.length());

        Outcome<Integer> lhs = Outcome.success(a).flatMap(f);
        Outcome<Integer> rhs = f.apply(a);

        assertThat(lhs).isEqualTo(rhs);
    }

    @Test
    void shouldSatisfyRightIdentityWhenFlatMappingSuccess() {
        // right identity: m.flatMap(success) == m
        Outcome<String> m = Outcome.success("hello");

        Outcome<String> result = m.flatMap(Outcome::success);

        assertThat(result).isEqualTo(m);
    }

    @Test
    void shouldSatisfyRightIdentityWhenFlatMappingFailure() {
        // right identity: flatMap is skipped on Failure, so m.flatMap(success) == m
        Outcome<String> m = Outcome.failure(Cause.of("error"));

        Outcome<String> result = m.flatMap(Outcome::success);

        assertThat(result).isSameAs(m);
    }

    @Test
    void shouldSatisfyAssociativityWhenChainingFlatMaps() {
        // associativity: m.flatMap(f).flatMap(g) == m.flatMap(x -> f(x).flatMap(g))
        Outcome<String> m = Outcome.success("hello");
        Outcome.CheckedFunction<String, Outcome<Integer>> f = v -> Outcome.success(v.length());
        Outcome.CheckedFunction<Integer, Outcome<String>> g = n -> Outcome.success("len=" + n);

        Outcome<String> lhs = m.flatMap(f).flatMap(g);
        Outcome<String> rhs = m.flatMap(x -> f.apply(x).flatMap(g));

        assertThat(lhs).isEqualTo(rhs);
    }
}
