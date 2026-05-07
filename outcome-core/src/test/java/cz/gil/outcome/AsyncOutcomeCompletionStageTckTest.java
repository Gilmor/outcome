package cz.gil.outcome;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Behavioral parity tests for {@code AsyncOutcome.toCompletionStage()} against key
 * {@link CompletionStage} contracts (NFR17). Adapted from OpenJDK CompletableFutureTest — focused
 * extraction of key contracts, not a full copy.
 */
class AsyncOutcomeCompletionStageTckTest {

    // Dependent action fires immediately on already-completed stage
    @Test
    void thenApplyOnCompletedSuccessRunsSynchronously() {
        AsyncOutcome<String> ao = AsyncOutcome.success("hello");
        CompletionStage<String> stage = ao.toCompletionStage();

        AtomicBoolean ran = new AtomicBoolean(false);
        String result = stage
            .thenApply(v -> { ran.set(true); return v.toUpperCase(); })
            .toCompletableFuture()
            .join();

        assertThat(ran).isTrue();
        assertThat(result).isEqualTo("HELLO");
    }

    // Dependent action fires after async resolution
    @Test
    void thenApplyOnPendingSuccessRunsAfterCompletion() {
        CompletableFuture<String> pending = new CompletableFuture<>();
        AsyncOutcome<String> ao = AsyncOutcome.of(pending);
        CompletionStage<String> stage = ao.toCompletionStage();

        CompletableFuture<String> downstream = stage
            .thenApply(String::toUpperCase)
            .toCompletableFuture();

        assertThat(downstream).isNotDone();
        pending.complete("hello");

        assertThat(downstream.join()).isEqualTo("HELLO");
    }

    // exceptionally receives CompletionException(CauseException) — thenCompose relays via encodeRelay
    @Test
    void exceptionallyHandlesCauseException() {
        Cause cause = Cause.of("failed");
        AsyncOutcome<String> ao = AsyncOutcome.failure(cause);

        // thenCompose wraps CauseException in CompletionException — unwrap to access CauseException
        String recovered = ao.toCompletionStage()
            .exceptionally(ex -> {
                assertThat(ex).isInstanceOf(CompletionException.class);
                assertThat(ex.getCause()).isInstanceOf(CauseException.class);
                return ((CauseException) ex.getCause()).cause().message();
            })
            .toCompletableFuture()
            .join();

        assertThat(recovered).isEqualTo("failed");
    }

    // thenCompose flattens nested stage correctly
    @Test
    void thenComposeFlattensCorrectly() {
        AsyncOutcome<Integer> ao = AsyncOutcome.success(3);

        Integer result = ao.toCompletionStage()
            .thenCompose(n -> CompletableFuture.completedFuture(n * 2))
            .toCompletableFuture()
            .join();

        assertThat(result).isEqualTo(6);
    }

    // handle(BiFunction) sees null-exception on success, null-value on failure
    @Test
    void handleReceivesBothValueAndExceptionPaths() {
        AsyncOutcome<String> success = AsyncOutcome.success("ok");
        AtomicReference<String> seenValue = new AtomicReference<>();
        AtomicReference<Throwable> seenEx = new AtomicReference<>();

        success.toCompletionStage()
            .handle((v, ex) -> { seenValue.set(v); seenEx.set(ex); return v; })
            .toCompletableFuture()
            .join();

        assertThat(seenValue.get()).isEqualTo("ok");
        assertThat(seenEx.get()).isNull();

        Cause cause = Cause.of("boom");
        AsyncOutcome<String> failure = AsyncOutcome.failure(cause);
        AtomicReference<String> seenValue2 = new AtomicReference<>();
        AtomicReference<Throwable> seenEx2 = new AtomicReference<>();

        failure.toCompletionStage()
            .handle((v, ex) -> { seenValue2.set(v); seenEx2.set(ex); return "recovered"; })
            .toCompletableFuture()
            .join();

        // thenCompose wraps CauseException in CompletionException
        assertThat(seenValue2.get()).isNull();
        assertThat(seenEx2.get()).isInstanceOf(CompletionException.class);
        assertThat(seenEx2.get().getCause()).isInstanceOf(CauseException.class);
    }

    // whenComplete fires for both success and failure
    @Test
    void whenCompleteObservesCompletionOnBothPaths() {
        AtomicBoolean successFired = new AtomicBoolean(false);
        AsyncOutcome.success("x")
            .toCompletionStage()
            .whenComplete((v, ex) -> successFired.set(ex == null && "x".equals(v)))
            .toCompletableFuture()
            .join();

        assertThat(successFired).isTrue();

        // thenCompose wraps CauseException in CompletionException — whenComplete sees the wrapper
        AtomicBoolean failureFired = new AtomicBoolean(false);
        AsyncOutcome.failure(Cause.of("err"))
            .toCompletionStage()
            .whenComplete((v, ex) -> failureFired.set(
                ex instanceof CompletionException ce && ce.getCause() instanceof CauseException))
            .exceptionally(ex -> null)
            .toCompletableFuture()
            .join();

        assertThat(failureFired).isTrue();
    }

    // thenAccept consumes success value as terminal consumer
    @Test
    void thenAcceptConsumesSuccessValue() {
        AtomicReference<String> consumed = new AtomicReference<>();
        AsyncOutcome.success("consumed")
            .toCompletionStage()
            .thenAccept(consumed::set)
            .toCompletableFuture()
            .join();

        assertThat(consumed.get()).isEqualTo("consumed");
    }

    // Cancellation of downstream stage does not affect upstream (standard CS contract)
    @Test
    void cancellationOfDownstreamStageDoesNotAffectUpstream() {
        CompletableFuture<String> pending = new CompletableFuture<>();
        AsyncOutcome<String> ao = AsyncOutcome.of(pending);

        CompletableFuture<String> downstream = ao.toCompletionStage()
            .thenApply(String::toUpperCase)
            .toCompletableFuture();

        downstream.cancel(true);

        assertThat(downstream.isCancelled()).isTrue();
        assertThat(pending).isNotDone();
    }
}
