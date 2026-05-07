package cz.gil.outcome;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CrossTypeCompositionTest {

    private static final Executor DIRECT = Runnable::run;

    // --- AC1: toAsync() already-completed lift ---

    @Test
    void shouldLiftSuccessToAlreadyCompletedAsyncOutcome() {
        Outcome<String> ok = Outcome.success("hello");
        AsyncOutcome<String> async = ok.toAsync();
        assertThat(async.join()).isEqualTo(Outcome.success("hello"));
    }

    @Test
    void shouldLiftFailureToAlreadyCompletedAsyncOutcome() {
        Cause cause = Cause.of("error");
        Outcome<String> fail = Outcome.failure(cause);
        AsyncOutcome<String> async = fail.toAsync();
        Outcome<String> result = async.join();
        assertThat(result.isFailure()).isTrue();
        assertThat(result).isEqualTo(Outcome.failure(cause));
    }

    @Test
    void shouldPreserveNullSuccessValueInToAsync() {
        Outcome<String> ok = Outcome.success(null);
        AsyncOutcome<String> async = ok.toAsync();
        assertThat(async.join()).isEqualTo(Outcome.success(null));
    }

    @Test
    void shouldPreserveNullSuccessValueInToAsyncWithExecutor() {
        Outcome<String> ok = Outcome.success(null);
        AsyncOutcome<String> async = ok.toAsync(DIRECT);
        assertThat(async.join()).isEqualTo(Outcome.success(null));
    }

    // --- AC2: toAsync(executor) executor-bound lift ---

    @Test
    void shouldLiftSuccessToAsyncOutcomeOnGivenExecutor() {
        AtomicReference<String> threadName = new AtomicReference<>();
        Executor capturingExecutor = r -> {
            threadName.set("captured");
            r.run();
        };
        Outcome<String> ok = Outcome.success("hello");
        AsyncOutcome<String> async = ok.toAsync(capturingExecutor);
        Outcome<String> result = async.join();
        assertThat(result).isEqualTo(Outcome.success("hello"));
        assertThat(threadName.get()).isEqualTo("captured");
    }

    @Test
    void shouldLiftFailureToAsyncOutcomeOnGivenExecutor() {
        AtomicReference<String> threadName = new AtomicReference<>();
        Executor capturingExecutor = r -> {
            threadName.set("captured");
            r.run();
        };
        Cause cause = Cause.of("error");
        Outcome<String> fail = Outcome.failure(cause);
        AsyncOutcome<String> async = fail.toAsync(capturingExecutor);
        Outcome<String> result = async.join();
        assertThat(result.isFailure()).isTrue();
        assertThat(result).isEqualTo(Outcome.failure(cause));
        assertThat(threadName.get()).isEqualTo("captured");
    }

    @Test
    void shouldThrowNpeWhenToAsyncExecutorIsNull() {
        Outcome<String> ok = Outcome.success("hello");
        assertThatThrownBy(() -> ok.toAsync(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldThrowNpeWhenToAsyncExecutorIsNullForFailure() {
        Outcome<String> fail = Outcome.failure(Cause.of("error"));
        assertThatThrownBy(() -> fail.toAsync(null))
                .isInstanceOf(NullPointerException.class);
    }

    // --- AC3: sync Outcome in async pipeline (FR29) ---

    @Test
    void shouldIntegrateSyncOutcomeIntoAsyncPipeline() {
        AsyncOutcome<String> async = AsyncOutcome.success("42");
        Outcome<Integer> result = async
                .flatMap(s -> Outcome.of(() -> Integer.parseInt(s)))
                .join();
        assertThat(result).isEqualTo(Outcome.success(42));
    }

    @Test
    void shouldShortCircuitSyncFlatMapWhenAsyncFailure() {
        Cause cause = Cause.of("upstream failure");
        AsyncOutcome<String> async = AsyncOutcome.failure(cause);
        Outcome<Integer> result = async
                .flatMap(s -> Outcome.of(() -> Integer.parseInt(s)))
                .join();
        assertThat(result.isFailure()).isTrue();
        assertThat(result).isEqualTo(Outcome.failure(cause));
    }

    // --- AC5: exception in sync step captured as Failure ---

    @Test
    void shouldCaptureSyncFlatMapExceptionAsFailure() {
        AsyncOutcome<String> async = AsyncOutcome.success("not-a-number");
        Outcome<Integer> result = async
                .flatMap(s -> Outcome.of(() -> Integer.parseInt(s)))
                .join();
        assertThat(result.isFailure()).isTrue();
    }

    // --- AC4: full mixed pipeline (FR30) ---

    @Test
    void shouldExecuteMixedSyncAsyncPipelineInSequence() {
        Outcome<Integer> result = Outcome.success("42")
                .toAsync()
                .flatMap(s -> Outcome.of(() -> Integer.parseInt(s)))
                .flatMapAsync(n -> AsyncOutcome.supply(() -> n * 2, DIRECT))
                .join();
        assertThat(result).isEqualTo(Outcome.success(84));
    }

    @Test
    void shouldPropagateFailureThroughMixedPipeline() {
        Cause cause = Cause.of("initial failure");
        Outcome<Integer> result = Outcome.<String>failure(cause)
                .toAsync()
                .flatMap(s -> Outcome.of(() -> Integer.parseInt(s)))
                .flatMapAsync(n -> AsyncOutcome.supply(() -> n * 2, DIRECT))
                .join();
        assertThat(result.isFailure()).isTrue();
        assertThat(result).isEqualTo(Outcome.failure(cause));
    }

    // --- join(Duration) scenarios ---

    @Test
    void shouldReturnFailureWithTimeoutCauseWhenJoinExceedsDuration() {
        AsyncOutcome<String> ao = AsyncOutcome.of(new CompletableFuture<>());
        Duration timeout = Duration.ofMillis(50);

        Outcome<String> result = ao.join(timeout);
        assertThat(result.isFailure()).isTrue();
        assertThat(result).isEqualTo(Outcome.failure(Cause.of("Timeout after " + timeout)));
    }

    @Test
    void shouldReturnSuccessWhenJoinCompletesWithinDuration() {
        AsyncOutcome<String> ao = AsyncOutcome.success("fast");

        Outcome<String> result = ao.join(Duration.ofSeconds(1));
        assertThat(result.isSuccess()).isTrue();
        assertThat(result).isEqualTo(Outcome.success("fast"));
    }
}
