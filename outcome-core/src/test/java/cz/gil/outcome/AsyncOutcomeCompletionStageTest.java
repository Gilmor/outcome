package cz.gil.outcome;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

// NOTE: thenCompose() relays exceptions via encodeRelay(), wrapping them in CompletionException.
// Handlers in exceptionally/handle/whenComplete receive CompletionException(CauseException),
// not CauseException directly. Tests document this actual Java behavior.

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AsyncOutcomeCompletionStageTest {

    // AC1: toCompletionStage() completes normally on Success

    @Test
    void shouldCompleteNormallyWithValueOnSuccess() {
        AsyncOutcome<String> ao = AsyncOutcome.success("hello");

        CompletionStage<String> stage = ao.toCompletionStage();
        String result = stage.toCompletableFuture().join();

        assertThat(result).isEqualTo("hello");
    }

    @Test
    void shouldCompleteNormallyWithNullValueOnSuccess() {
        AsyncOutcome<String> ao = AsyncOutcome.success(null);

        CompletionStage<String> stage = ao.toCompletionStage();
        String result = stage.toCompletableFuture().join();

        assertThat(result).isNull();
    }

    // AC2: toCompletionStage() completes exceptionally on Failure

    @Test
    void shouldCompleteExceptionallyWithCauseExceptionOnFailure() {
        Cause cause = Cause.of("something failed");
        AsyncOutcome<String> ao = AsyncOutcome.failure(cause);

        CompletionStage<String> stage = ao.toCompletionStage();

        assertThatThrownBy(() -> stage.toCompletableFuture().join())
            .isInstanceOf(CompletionException.class)
            .hasCauseInstanceOf(CauseException.class);
    }

    @Test
    void shouldPreserveOriginalCauseInCauseException() {
        Cause originalCause = Cause.of("original error");
        AsyncOutcome<String> ao = AsyncOutcome.failure(originalCause);

        CompletionStage<String> stage = ao.toCompletionStage();

        assertThatThrownBy(() -> stage.toCompletableFuture().join())
            .isInstanceOf(CompletionException.class)
            .cause()
            .isInstanceOf(CauseException.class)
            .satisfies(cause -> assertThat(((CauseException) cause).cause()).isEqualTo(originalCause));
    }

    // AC3: Standard CompletionStage chaining

    @Test
    void shouldSupportThenApplyChaining() {
        AsyncOutcome<String> ao = AsyncOutcome.success("hello");

        String result = ao.toCompletionStage()
            .thenApply(String::toUpperCase)
            .toCompletableFuture()
            .join();

        assertThat(result).isEqualTo("HELLO");
    }

    @Test
    void shouldSupportExceptionallyRecovery() {
        Cause cause = Cause.of("error msg");
        AsyncOutcome<String> ao = AsyncOutcome.failure(cause);

        // thenCompose wraps CauseException in CompletionException — unwrap to reach CauseException
        String recovered = ao.toCompletionStage()
            .exceptionally(ex -> {
                Throwable unwrapped = ex instanceof CompletionException ? ex.getCause() : ex;
                return unwrapped instanceof CauseException ce ? ce.cause().message() : "unknown";
            })
            .toCompletableFuture()
            .join();

        assertThat(recovered).isEqualTo("error msg");
    }

    @Test
    void shouldSupportThenComposeChaining() {
        AsyncOutcome<String> ao = AsyncOutcome.success("hello");

        String result = ao.toCompletionStage()
            .thenCompose(v -> CompletableFuture.completedFuture(v + " world"))
            .toCompletableFuture()
            .join();

        assertThat(result).isEqualTo("hello world");
    }

    // AC4: toCompletableFuture() returns underlying CompletableFuture<Outcome<T>>

    @Test
    void shouldReturnUnderlyingCompletableFutureViaToCompletableFuture() {
        AsyncOutcome<String> ao = AsyncOutcome.success("value");

        CompletableFuture<Outcome<String>> cf = ao.toCompletableFuture();
        Outcome<String> outcome = cf.join();

        assertThat(outcome).isEqualTo(Outcome.success("value"));
    }

    // AC5: AsyncOutcome is NOT Serializable

    @Test
    void shouldNotBeSerializable() {
        assertThat(AsyncOutcome.success("x")).isNotInstanceOf(java.io.Serializable.class);
    }
}
