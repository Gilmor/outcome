package cz.gil.outcome;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class AsyncOutcomeTest {

    private static final Executor DIRECT = Runnable::run;

    // --- Story 3.1: AsyncOutcome Factories & Basic State ---

    // success() factory

    @Test
    void shouldReturnSuccessWhenSuccessFactoryCalled() {
        AsyncOutcome<String> ao = AsyncOutcome.success("hello");
        Outcome<String> result = ao.join();
        assertThat(result).isEqualTo(Outcome.success("hello"));
    }

    @Test
    void shouldAllowNullSuccessValueInSuccessFactory() {
        AsyncOutcome<String> ao = AsyncOutcome.success(null);
        Outcome<String> result = ao.join();
        assertThat(result).isEqualTo(Outcome.success(null));
    }

    // failure() factory

    @Test
    void shouldReturnFailureWhenFailureFactoryCalled() {
        Cause cause = Cause.of("something went wrong");
        AsyncOutcome<String> ao = AsyncOutcome.failure(cause);
        Outcome<String> result = ao.join();
        assertThat(result).isEqualTo(Outcome.failure(cause));
    }

    // of(CF) — normal completion

    @Test
    void shouldWrapNormallyCompletedFutureAsSuccess() {
        CompletableFuture<String> cf = CompletableFuture.completedFuture("value");
        AsyncOutcome<String> ao = AsyncOutcome.of(cf);
        Outcome<String> result = ao.join();
        assertThat(result).isEqualTo(Outcome.success("value"));
    }

    // of(CF) — exceptional completion (exception capture)

    @Test
    void shouldCaptureExceptionAsFailureWhenFutureCompletesExceptionally() {
        CompletableFuture<String> cf = new CompletableFuture<>();
        RuntimeException ex = new RuntimeException("boom");
        cf.completeExceptionally(ex);

        AsyncOutcome<String> ao = AsyncOutcome.of(cf);
        Outcome<String> result = ao.join();

        assertThat(result.isFailure()).isTrue();
        Outcome.Failure<String> failure = (Outcome.Failure<String>) result;
        assertThat(failure.cause().message()).isEqualTo("boom");
    }

    @Test
    void shouldNeverCompleteUnderlyingCfExceptionallyWhenFutureThrows() {
        CompletableFuture<String> cf = new CompletableFuture<>();
        cf.completeExceptionally(new RuntimeException("boom"));

        AsyncOutcome<String> ao = AsyncOutcome.of(cf);

        assertThat(ao.toCompletableFuture().isCompletedExceptionally()).isFalse();
    }

    // of(CF, errorMapper) — custom error mapping

    @Test
    void shouldApplyErrorMapperWhenFutureCompletesExceptionallyWithCustomMapper() {
        CompletableFuture<String> cf = new CompletableFuture<>();
        cf.completeExceptionally(new RuntimeException("original"));

        Cause customCause = Cause.of("mapped error");
        AsyncOutcome<String> ao = AsyncOutcome.of(cf, t -> customCause);
        Outcome<String> result = ao.join();

        assertThat(result).isEqualTo(Outcome.failure(customCause));
    }

    // supply(Supplier, Executor) — async supplier

    @Test
    void shouldRunSupplierOnGivenExecutorAndWrapAsSuccess() {
        AsyncOutcome<String> ao = AsyncOutcome.supply(() -> "computed", DIRECT);
        Outcome<String> result = ao.join();
        assertThat(result).isEqualTo(Outcome.success("computed"));
    }

    @Test
    void shouldCaptureSupplierExceptionAsFailureInSupply() {
        RuntimeException ex = new RuntimeException("supplier failed");
        AsyncOutcome<String> ao = AsyncOutcome.supply(() -> { throw ex; }, DIRECT);
        Outcome<String> result = ao.join();

        assertThat(result.isFailure()).isTrue();
        Outcome.Failure<String> failure = (Outcome.Failure<String>) result;
        assertThat(failure.cause().message()).isEqualTo("supplier failed");
    }

    // supplyOutcome(Supplier<Outcome<T>>, Executor) — async Outcome supplier

    @Test
    void shouldRunOutcomeSupplierOnGivenExecutorAndPreserveOutcome() {
        Outcome<String> innerOutcome = Outcome.success("from-supplier");
        AsyncOutcome<String> ao = AsyncOutcome.supplyOutcome(() -> innerOutcome, DIRECT);
        Outcome<String> result = ao.join();
        assertThat(result).isEqualTo(innerOutcome);
    }

    @Test
    void shouldCaptureOutcomeSupplierExceptionAsFailureInSupplyOutcome() {
        RuntimeException ex = new RuntimeException("outcome-supplier failed");
        AsyncOutcome<String> ao = AsyncOutcome.supplyOutcome(() -> { throw ex; }, DIRECT);
        Outcome<String> result = ao.join();

        assertThat(result.isFailure()).isTrue();
        Outcome.Failure<String> failure = (Outcome.Failure<String>) result;
        assertThat(failure.cause().message()).isEqualTo("outcome-supplier failed");
    }

    // join() — blocking unwrap, never throws

    @Test
    void shouldReturnOutcomeFromJoinWithoutThrowing() {
        AsyncOutcome<Integer> ao = AsyncOutcome.success(42);
        Outcome<Integer> result = ao.join();
        assertThat(result).isEqualTo(Outcome.success(42));
        assertThat(result.isSuccess()).isTrue();
    }

    // join(Duration) — blocking unwrap with timeout

    @Test
    void shouldReturnFailureWithTimeoutCauseWhenJoinTimesOut() {
        CompletableFuture<String> neverComplete = new CompletableFuture<>();

        AsyncOutcome<String> ao = AsyncOutcome.of(neverComplete);
        Outcome<String> result = ao.join(Duration.ofMillis(50));

        assertThat(result.isFailure()).isTrue();
        Outcome.Failure<String> failure = (Outcome.Failure<String>) result;
        assertThat(failure.cause().message()).startsWith("Timeout after");
    }

    // toCompletableFuture() — raw access

    @Test
    void shouldReturnUnderlyingCompletableFutureFromToCompletableFuture() {
        AsyncOutcome<String> ao = AsyncOutcome.success("test");
        CompletableFuture<Outcome<String>> cf = ao.toCompletableFuture();

        assertThat(cf).isNotNull();
        assertThat(cf.isDone()).isTrue();
        assertThat(cf.isCompletedExceptionally()).isFalse();
        assertThat(cf.join()).isEqualTo(Outcome.success("test"));
    }

    // --- Story 3.2: AsyncOutcome Transformations & Chaining ---

    // map — Success path

    @Test
    void shouldApplyMapperToSuccessValueWhenMapCalled() {
        AsyncOutcome<Integer> ao = AsyncOutcome.success(5)
            .map(v -> v * 2);
        Outcome<Integer> result = ao.join();
        assertThat(result).isEqualTo(Outcome.success(10));
    }

    // map — Failure short-circuit

    @Test
    void shouldShortCircuitMapWhenFailure() {
        AtomicBoolean invoked = new AtomicBoolean(false);
        Cause cause = Cause.of("fail");
        AsyncOutcome<Integer> ao = AsyncOutcome.<Integer>failure(cause)
            .map(v -> { invoked.set(true); return v * 2; });
        Outcome<Integer> result = ao.join();

        assertThat(invoked.get()).isFalse();
        assertThat(result).isEqualTo(Outcome.failure(cause));
    }

    // mapAsync — Success path with executor

    @Test
    void shouldWrapCfResultAsSuccessWhenMapAsyncCalled() {
        AsyncOutcome<String> ao = AsyncOutcome.success("hello")
            .mapAsync(v -> CompletableFuture.completedFuture(v.toUpperCase()), DIRECT);
        Outcome<String> result = ao.join();
        assertThat(result).isEqualTo(Outcome.success("HELLO"));
    }

    // mapAsync — Failure short-circuit

    @Test
    void shouldShortCircuitMapAsyncWhenFailure() {
        AtomicBoolean invoked = new AtomicBoolean(false);
        Cause cause = Cause.of("fail");
        AsyncOutcome<String> ao = AsyncOutcome.<String>failure(cause)
            .mapAsync(v -> { invoked.set(true); return CompletableFuture.completedFuture(v); }, DIRECT);
        Outcome<String> result = ao.join();

        assertThat(invoked.get()).isFalse();
        assertThat(result).isEqualTo(Outcome.failure(cause));
    }

    // flatMap — Success path

    @Test
    void shouldFlattenOutcomeReturnedByFlatMapMapper() {
        AsyncOutcome<Integer> ao = AsyncOutcome.success("hello")
            .flatMap(v -> Outcome.success(v.length()));
        Outcome<Integer> result = ao.join();
        assertThat(result).isEqualTo(Outcome.success(5));
    }

    @Test
    void shouldReturnFailureOutcomeFromFlatMapMapper() {
        Cause mappedCause = Cause.of("mapped failure");
        AsyncOutcome<String> ao = AsyncOutcome.success("hello")
            .flatMap(v -> Outcome.failure(mappedCause));
        Outcome<String> result = ao.join();
        assertThat(result).isEqualTo(Outcome.failure(mappedCause));
    }

    // flatMap — Failure short-circuit

    @Test
    void shouldShortCircuitFlatMapWhenFailure() {
        AtomicBoolean invoked = new AtomicBoolean(false);
        Cause cause = Cause.of("fail");
        AsyncOutcome<String> ao = AsyncOutcome.<String>failure(cause)
            .flatMap(v -> { invoked.set(true); return Outcome.success(v); });
        Outcome<String> result = ao.join();

        assertThat(invoked.get()).isFalse();
        assertThat(result).isEqualTo(Outcome.failure(cause));
    }

    // flatMapAsync — Success path

    @Test
    void shouldFlattenAsyncOutcomeReturnedByFlatMapAsyncMapper() {
        AsyncOutcome<String> ao = AsyncOutcome.success("hello")
            .flatMapAsync(v -> AsyncOutcome.success(v.toUpperCase()));
        Outcome<String> result = ao.join();
        assertThat(result).isEqualTo(Outcome.success("HELLO"));
    }

    // flatMapAsync — Failure short-circuit

    @Test
    void shouldShortCircuitFlatMapAsyncWhenFailure() {
        AtomicBoolean invoked = new AtomicBoolean(false);
        Cause cause = Cause.of("fail");
        AsyncOutcome<String> ao = AsyncOutcome.<String>failure(cause)
            .flatMapAsync(v -> { invoked.set(true); return AsyncOutcome.success(v); });
        Outcome<String> result = ao.join();

        assertThat(invoked.get()).isFalse();
        assertThat(result).isEqualTo(Outcome.failure(cause));
    }

    // Exception capture in map

    @Test
    void shouldCaptureMapperExceptionAsFailureInMap() {
        RuntimeException ex = new RuntimeException("mapper blew up");
        AsyncOutcome<String> ao = AsyncOutcome.success("hello")
            .map(v -> { throw ex; });
        Outcome<String> result = ao.join();

        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<String>) result).cause().message()).isEqualTo("mapper blew up");
        assertThat(ao.toCompletableFuture().isCompletedExceptionally()).isFalse();
    }

    // Exception capture in flatMapAsync

    @Test
    void shouldCaptureMapperExceptionAsFailureInFlatMapAsync() {
        RuntimeException ex = new RuntimeException("async mapper blew up");
        AsyncOutcome<String> ao = AsyncOutcome.success("hello")
            .flatMapAsync(v -> { throw ex; });
        Outcome<String> result = ao.join();

        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<String>) result).cause().message()).isEqualTo("async mapper blew up");
        assertThat(ao.toCompletableFuture().isCompletedExceptionally()).isFalse();
    }

    // Exception capture in mapAsync

    @Test
    void shouldCaptureMapperExceptionAsFailureInMapAsync() {
        RuntimeException ex = new RuntimeException("mapAsync mapper blew up");
        AsyncOutcome<String> ao = AsyncOutcome.success("hello")
            .mapAsync(v -> { throw ex; });
        Outcome<String> result = ao.join();

        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<String>) result).cause().message()).isEqualTo("mapAsync mapper blew up");
        assertThat(ao.toCompletableFuture().isCompletedExceptionally()).isFalse();
    }

    // Exception capture in flatMap

    @Test
    void shouldCaptureMapperExceptionAsFailureInFlatMap() {
        RuntimeException ex = new RuntimeException("flatMap mapper blew up");
        AsyncOutcome<String> ao = AsyncOutcome.success("hello")
            .flatMap(v -> { throw ex; });
        Outcome<String> result = ao.join();

        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<String>) result).cause().message()).isEqualTo("flatMap mapper blew up");
        assertThat(ao.toCompletableFuture().isCompletedExceptionally()).isFalse();
    }

    // mapAsync — Success path without executor

    @Test
    void shouldWrapCfResultAsSuccessWhenMapAsyncCalledWithoutExecutor() {
        AsyncOutcome<String> ao = AsyncOutcome.success("hello")
            .mapAsync(v -> CompletableFuture.completedFuture(v.toUpperCase()));
        Outcome<String> result = ao.join();
        assertThat(result).isEqualTo(Outcome.success("HELLO"));
    }

    // mapAsync — Failure short-circuit without executor

    @Test
    void shouldShortCircuitMapAsyncWithoutExecutorWhenFailure() {
        AtomicBoolean invoked = new AtomicBoolean(false);
        Cause cause = Cause.of("fail");
        AsyncOutcome<String> ao = AsyncOutcome.<String>failure(cause)
            .mapAsync(v -> { invoked.set(true); return CompletableFuture.completedFuture(v); });
        Outcome<String> result = ao.join();

        assertThat(invoked.get()).isFalse();
        assertThat(result).isEqualTo(Outcome.failure(cause));
    }

    // Executor variants — flatMap on given executor

    @Test
    void shouldFlatMapOnGivenExecutor() {
        AtomicReference<String> executorThread = new AtomicReference<>();
        Executor trackingExecutor = r -> {
            executorThread.set("tracked-thread");
            r.run();
        };
        AsyncOutcome<Integer> ao = AsyncOutcome.success("hello")
            .flatMap(v -> Outcome.success(v.length()), trackingExecutor);
        Outcome<Integer> result = ao.join();

        assertThat(result).isEqualTo(Outcome.success(5));
        assertThat(executorThread.get()).isEqualTo("tracked-thread");
    }

    // Executor variants — mapAsync on given executor

    @Test
    void shouldMapAsyncOnGivenExecutor() {
        AtomicReference<String> executorThread = new AtomicReference<>();
        Executor trackingExecutor = r -> {
            executorThread.set("tracked-thread");
            r.run();
        };
        AsyncOutcome<String> ao = AsyncOutcome.success("hello")
            .mapAsync(v -> CompletableFuture.completedFuture(v.toUpperCase()), trackingExecutor);
        Outcome<String> result = ao.join();

        assertThat(result).isEqualTo(Outcome.success("HELLO"));
        assertThat(executorThread.get()).isEqualTo("tracked-thread");
    }

    // Executor variants — map on given executor

    @Test
    void shouldApplyMapOnGivenExecutor() {
        AtomicReference<String> executorThread = new AtomicReference<>();
        Executor trackingExecutor = r -> {
            executorThread.set("tracked-thread");
            r.run();
        };
        AsyncOutcome<Integer> ao = AsyncOutcome.success(3)
            .map(v -> v + 1, trackingExecutor);
        Outcome<Integer> result = ao.join();

        assertThat(result).isEqualTo(Outcome.success(4));
        assertThat(executorThread.get()).isEqualTo("tracked-thread");
    }

    // Executor variants — flatMapAsync on given executor

    @Test
    void shouldFlatMapAsyncOnGivenExecutor() {
        AtomicReference<String> executorThread = new AtomicReference<>();
        Executor trackingExecutor = r -> {
            executorThread.set("tracked-thread");
            r.run();
        };
        AsyncOutcome<String> ao = AsyncOutcome.success("hello")
            .flatMapAsync(v -> AsyncOutcome.success(v + "!"), trackingExecutor);
        Outcome<String> result = ao.join();

        assertThat(result).isEqualTo(Outcome.success("hello!"));
        assertThat(executorThread.get()).isEqualTo("tracked-thread");
    }

    // --- Story 3.3: AsyncOutcome Timeout, Recovery & Side Effects ---

    // timeout — expiry path

    @Test
    void shouldReturnTimeoutCauseFailureWhenFutureDoesNotCompleteInTime() {
        CompletableFuture<String> never = new CompletableFuture<>();
        AsyncOutcome<String> ao = AsyncOutcome.of(never)
            .timeout(Duration.ofMillis(50), Cause.of("timed out"));
        Outcome<String> result = ao.join();

        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<String>) result).cause().message()).isEqualTo("timed out");
        assertThat(never.isCancelled()).isFalse();
    }

    // timeout — completes before expiry

    @Test
    void shouldReturnOriginalResultWhenCompletesBeforeTimeout() {
        CompletableFuture<String> cf = CompletableFuture.completedFuture("ok");
        AsyncOutcome<String> ao = AsyncOutcome.of(cf)
            .timeout(Duration.ofSeconds(5), Cause.of("timed out"));
        Outcome<String> result = ao.join();

        assertThat(result).isEqualTo(Outcome.success("ok"));
    }

    // peek — Success path

    @Test
    void shouldExecutePeekActionOnSuccessValue() {
        AtomicReference<String> captured = new AtomicReference<>();
        AsyncOutcome<String> ao = AsyncOutcome.success("hello")
            .peek(v -> captured.set(v));
        Outcome<String> result = ao.join();

        assertThat(captured.get()).isEqualTo("hello");
        assertThat(result).isEqualTo(Outcome.success("hello"));
    }

    // peek — Failure short-circuit

    @Test
    void shouldNotInvokePeekActionOnFailure() {
        AtomicBoolean invoked = new AtomicBoolean(false);
        Cause cause = Cause.of("fail");
        AsyncOutcome<String> ao = AsyncOutcome.<String>failure(cause)
            .peek(v -> invoked.set(true));
        Outcome<String> result = ao.join();

        assertThat(invoked.get()).isFalse();
        assertThat(result).isEqualTo(Outcome.failure(cause));
    }

    // peekCause — Failure path

    @Test
    void shouldExecutePeekCauseActionOnFailureCause() {
        AtomicReference<String> captured = new AtomicReference<>();
        Cause cause = Cause.of("something failed");
        AsyncOutcome<String> ao = AsyncOutcome.<String>failure(cause)
            .peekCause(c -> captured.set(c.message()));
        Outcome<String> result = ao.join();

        assertThat(captured.get()).isEqualTo("something failed");
        assertThat(result).isEqualTo(Outcome.failure(cause));
    }

    // peekCause — Success short-circuit

    @Test
    void shouldNotInvokePeekCauseActionOnSuccess() {
        AtomicBoolean invoked = new AtomicBoolean(false);
        AsyncOutcome<String> ao = AsyncOutcome.success("hello")
            .peekCause(c -> invoked.set(true));
        Outcome<String> result = ao.join();

        assertThat(invoked.get()).isFalse();
        assertThat(result).isEqualTo(Outcome.success("hello"));
    }

    // tap — routes to appropriate action

    @Test
    void shouldInvokeSuccessActionInTapOnSuccess() {
        AtomicBoolean successInvoked = new AtomicBoolean(false);
        AtomicBoolean failureInvoked = new AtomicBoolean(false);
        AsyncOutcome<String> ao = AsyncOutcome.success("hello")
            .tap(v -> successInvoked.set(true), c -> failureInvoked.set(true));
        Outcome<String> result = ao.join();

        assertThat(successInvoked.get()).isTrue();
        assertThat(failureInvoked.get()).isFalse();
        assertThat(result).isEqualTo(Outcome.success("hello"));
    }

    @Test
    void shouldInvokeFailureActionInTapOnFailure() {
        AtomicBoolean successInvoked = new AtomicBoolean(false);
        AtomicBoolean failureInvoked = new AtomicBoolean(false);
        Cause cause = Cause.of("tap-fail");
        AsyncOutcome<String> ao = AsyncOutcome.<String>failure(cause)
            .tap(v -> successInvoked.set(true), c -> failureInvoked.set(true));
        Outcome<String> result = ao.join();

        assertThat(successInvoked.get()).isFalse();
        assertThat(failureInvoked.get()).isTrue();
        assertThat(result).isEqualTo(Outcome.failure(cause));
    }

    // recover — Failure path

    @Test
    void shouldRecoverFailureToSuccessValue() {
        AsyncOutcome<String> ao = AsyncOutcome.<String>failure(Cause.of("err"))
            .recover(c -> "recovered");
        Outcome<String> result = ao.join();

        assertThat(result).isEqualTo(Outcome.success("recovered"));
    }

    // recover — Success short-circuit

    @Test
    void shouldNotInvokeRecoverMapperOnSuccess() {
        AtomicBoolean invoked = new AtomicBoolean(false);
        AsyncOutcome<String> ao = AsyncOutcome.success("ok")
            .recover(c -> { invoked.set(true); return "recovered"; });
        Outcome<String> result = ao.join();

        assertThat(invoked.get()).isFalse();
        assertThat(result).isEqualTo(Outcome.success("ok"));
    }

    // recoverWith — Failure path

    @Test
    void shouldRecoverWithAsyncOutcomeOnFailure() {
        AsyncOutcome<String> ao = AsyncOutcome.<String>failure(Cause.of("err"))
            .recoverWithAsync(c -> AsyncOutcome.success("async-recovered"));
        Outcome<String> result = ao.join();

        assertThat(result).isEqualTo(Outcome.success("async-recovered"));
    }

    // recoverWith — Success short-circuit

    @Test
    void shouldNotInvokeRecoverWithMapperOnSuccess() {
        AtomicBoolean invoked = new AtomicBoolean(false);
        AsyncOutcome<String> ao = AsyncOutcome.success("ok")
            .recoverWithAsync(c -> { invoked.set(true); return AsyncOutcome.success("recovered"); });
        Outcome<String> result = ao.join();

        assertThat(invoked.get()).isFalse();
        assertThat(result).isEqualTo(Outcome.success("ok"));
    }

    // orElse — Failure path

    @Test
    void shouldReturnFallbackOnOrElseFailure() {
        AsyncOutcome<String> ao = AsyncOutcome.<String>failure(Cause.of("err"))
            .orElse(() -> AsyncOutcome.success("fallback"));
        Outcome<String> result = ao.join();

        assertThat(result).isEqualTo(Outcome.success("fallback"));
    }

    // orElse — Success short-circuit

    @Test
    void shouldNotInvokeOrElseSupplierOnSuccess() {
        AtomicBoolean invoked = new AtomicBoolean(false);
        AsyncOutcome<String> ao = AsyncOutcome.success("ok")
            .orElse(() -> { invoked.set(true); return AsyncOutcome.success("fallback"); });
        Outcome<String> result = ao.join();

        assertThat(invoked.get()).isFalse();
        assertThat(result).isEqualTo(Outcome.success("ok"));
    }

    // fold — both paths

    @Test
    void shouldFoldSuccessWithSuccessMapper() {
        AsyncOutcome<Integer> ao = AsyncOutcome.success("hello")
            .fold(c -> -1, v -> v.length());
        Outcome<Integer> result = ao.join();

        assertThat(result).isEqualTo(Outcome.success(5));
    }

    @Test
    void shouldFoldFailureWithFailureMapper() {
        AsyncOutcome<Integer> ao = AsyncOutcome.<String>failure(Cause.of("err"))
            .fold(c -> -1, v -> v.length());
        Outcome<Integer> result = ao.join();

        assertThat(result).isEqualTo(Outcome.success(-1));
    }

    // Exception capture in peek

    @Test
    void shouldCaptureActionExceptionAsFailureInPeek() {
        RuntimeException ex = new RuntimeException("peek blew up");
        AsyncOutcome<String> ao = AsyncOutcome.success("hello")
            .peek(v -> { throw ex; });
        Outcome<String> result = ao.join();

        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<String>) result).cause().message()).isEqualTo("peek blew up");
        assertThat(ao.toCompletableFuture().isCompletedExceptionally()).isFalse();
    }

    @Test
    void shouldCaptureMapperExceptionAsFailureInRecover() {
        RuntimeException ex = new RuntimeException("recover blew up");
        AsyncOutcome<String> ao = AsyncOutcome.<String>failure(Cause.of("err"))
            .recover(c -> { throw ex; });
        Outcome<String> result = ao.join();

        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<String>) result).cause().message()).isEqualTo("recover blew up");
        assertThat(ao.toCompletableFuture().isCompletedExceptionally()).isFalse();
    }

    @Test
    void shouldCaptureFlattenExceptionAsFailureInRecoverWith() {
        RuntimeException ex = new RuntimeException("recoverWith blew up");
        AsyncOutcome<String> ao = AsyncOutcome.<String>failure(Cause.of("err"))
            .recoverWithAsync(c -> { throw ex; });
        Outcome<String> result = ao.join();

        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<String>) result).cause().message()).isEqualTo("recoverWith blew up");
        assertThat(ao.toCompletableFuture().isCompletedExceptionally()).isFalse();
    }

    @Test
    void shouldCaptureActionExceptionAsFailureInPeekCause() {
        RuntimeException ex = new RuntimeException("peekCause blew up");
        AsyncOutcome<String> ao = AsyncOutcome.<String>failure(Cause.of("err"))
            .peekCause(c -> { throw ex; });
        Outcome<String> result = ao.join();

        assertThat(result.isFailure()).isTrue();
        assertThat(((CompositeCause) ((Outcome.Failure<String>) result).cause()).causes())
            .containsExactly(Cause.of("err"), Cause.of(ex));
        assertThat(ao.toCompletableFuture().isCompletedExceptionally()).isFalse();
    }

    @Test
    void shouldCaptureActionExceptionAsFailureInTap() {
        RuntimeException ex = new RuntimeException("tap blew up");
        AsyncOutcome<String> ao = AsyncOutcome.success("hello")
            .tap(v -> { throw ex; }, c -> {});
        Outcome<String> result = ao.join();

        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<String>) result).cause().message()).isEqualTo("tap blew up");
        assertThat(ao.toCompletableFuture().isCompletedExceptionally()).isFalse();
    }

    @Test
    void shouldCaptureSupplierExceptionAsFailureInOrElse() {
        RuntimeException ex = new RuntimeException("orElse blew up");
        AsyncOutcome<String> ao = AsyncOutcome.<String>failure(Cause.of("err"))
            .orElse(() -> { throw ex; });
        Outcome<String> result = ao.join();

        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<String>) result).cause().message()).isEqualTo("orElse blew up");
        assertThat(ao.toCompletableFuture().isCompletedExceptionally()).isFalse();
    }

    @Test
    void shouldCaptureMapperExceptionAsFailureInFold() {
        RuntimeException ex = new RuntimeException("fold blew up");
        AsyncOutcome<Integer> ao = AsyncOutcome.success("hello")
            .fold(c -> -1, v -> { throw ex; });
        Outcome<Integer> result = ao.join();

        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<Integer>) result).cause().message()).isEqualTo("fold blew up");
        assertThat(ao.toCompletableFuture().isCompletedExceptionally()).isFalse();
    }

    // Executor overloads

    @Test
    void shouldExecutePeekOnGivenExecutor() {
        AtomicReference<String> executorThread = new AtomicReference<>();
        Executor trackingExecutor = r -> {
            executorThread.set("tracked");
            r.run();
        };
        AtomicReference<String> captured = new AtomicReference<>();
        AsyncOutcome<String> ao = AsyncOutcome.success("hello")
            .peek(v -> captured.set(v), trackingExecutor);
        ao.join();

        assertThat(captured.get()).isEqualTo("hello");
        assertThat(executorThread.get()).isEqualTo("tracked");
    }

    @Test
    void shouldRecoverWithMapperOnGivenExecutor() {
        AtomicReference<String> executorThread = new AtomicReference<>();
        Executor trackingExecutor = r -> {
            executorThread.set("tracked");
            r.run();
        };
        AsyncOutcome<String> ao = AsyncOutcome.<String>failure(Cause.of("err"))
            .recover(c -> "recovered", trackingExecutor);
        Outcome<String> result = ao.join();

        assertThat(result).isEqualTo(Outcome.success("recovered"));
        assertThat(executorThread.get()).isEqualTo("tracked");
    }

    // Executor overloads — peekCause on given executor

    @Test
    void shouldExecutePeekCauseOnGivenExecutor() {
        AtomicReference<String> executorThread = new AtomicReference<>();
        Executor trackingExecutor = r -> {
            executorThread.set("tracked");
            r.run();
        };
        AtomicReference<String> captured = new AtomicReference<>();
        Cause cause = Cause.of("err");
        AsyncOutcome<String> ao = AsyncOutcome.<String>failure(cause)
            .peekCause(c -> captured.set(c.message()), trackingExecutor);
        ao.join();

        assertThat(captured.get()).isEqualTo("err");
        assertThat(executorThread.get()).isEqualTo("tracked");
    }

    // Executor overloads — tap on given executor

    @Test
    void shouldExecuteTapSuccessActionOnGivenExecutor() {
        AtomicReference<String> executorThread = new AtomicReference<>();
        Executor trackingExecutor = r -> {
            executorThread.set("tracked");
            r.run();
        };
        AtomicReference<String> captured = new AtomicReference<>();
        AsyncOutcome<String> ao = AsyncOutcome.success("hello")
            .tap(v -> captured.set(v), c -> {}, trackingExecutor);
        ao.join();

        assertThat(captured.get()).isEqualTo("hello");
        assertThat(executorThread.get()).isEqualTo("tracked");
    }

    // Executor overloads — recoverWith on given executor

    @Test
    void shouldRecoverWithAsyncOutcomeOnGivenExecutor() {
        AtomicReference<String> executorThread = new AtomicReference<>();
        Executor trackingExecutor = r -> {
            executorThread.set("tracked");
            r.run();
        };
        AsyncOutcome<String> ao = AsyncOutcome.<String>failure(Cause.of("err"))
            .recoverWithAsync(c -> AsyncOutcome.success("recovered"), trackingExecutor);
        Outcome<String> result = ao.join();

        assertThat(result).isEqualTo(Outcome.success("recovered"));
        assertThat(executorThread.get()).isEqualTo("tracked");
    }

    // Executor overloads — orElse on given executor

    @Test
    void shouldReturnFallbackOnOrElseFailureWithGivenExecutor() {
        AtomicReference<String> executorThread = new AtomicReference<>();
        Executor trackingExecutor = r -> {
            executorThread.set("tracked");
            r.run();
        };
        AsyncOutcome<String> ao = AsyncOutcome.<String>failure(Cause.of("err"))
            .orElse(() -> AsyncOutcome.success("fallback"), trackingExecutor);
        Outcome<String> result = ao.join();

        assertThat(result).isEqualTo(Outcome.success("fallback"));
        assertThat(executorThread.get()).isEqualTo("tracked");
    }

    // Executor overloads — fold on given executor

    @Test
    void shouldFoldSuccessWithSuccessMapperOnGivenExecutor() {
        AtomicReference<String> executorThread = new AtomicReference<>();
        Executor trackingExecutor = r -> {
            executorThread.set("tracked");
            r.run();
        };
        AsyncOutcome<Integer> ao = AsyncOutcome.success("hello")
            .fold(c -> -1, v -> v.length(), trackingExecutor);
        Outcome<Integer> result = ao.join();

        assertThat(result).isEqualTo(Outcome.success(5));
        assertThat(executorThread.get()).isEqualTo("tracked");
    }
}
