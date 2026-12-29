package cz.gil.outcome;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Items A5 to A8 and A10 of 0.2.0: new and renamed operations, promise, fatal errors. */
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class AsyncOutcomeOperationsTest {

    private static final Duration WAIT = Duration.ofSeconds(10);
    private static final Cause ERR = Cause.of("err");
    private static final AsyncOutcome<String> OK = AsyncOutcome.success("ok");
    private static final AsyncOutcome<String> FAIL = AsyncOutcome.failure(ERR);
    private static final AtomicInteger TASKS = new AtomicInteger();
    private static final Executor COUNTING = task -> {
        TASKS.incrementAndGet();
        task.run();
    };

    // --- A5, A6: each operation in both states, without and with an executor ---

    static Stream<Arguments> operations() {
        Cause mapped = Cause.of("mapped");
        Outcome<String> ok = Outcome.success("ok");
        Outcome<String> err = Outcome.failure(ERR);
        Outcome<String> mappedFailure = Outcome.failure(mapped);
        Outcome<String> back = Outcome.success("back");
        return Stream.of(
            arguments("mapCause", FAIL.mapCause(c -> mapped), FAIL.mapCause(c -> mapped, COUNTING), mappedFailure),
            arguments("mapCause success", OK.mapCause(c -> mapped), OK.mapCause(c -> mapped, COUNTING), ok),
            arguments("flatMapCause", FAIL.flatMapCause(c -> back), FAIL.flatMapCause(c -> back, COUNTING), back),
            arguments("flatMapCause to failure", FAIL.flatMapCause(c -> mappedFailure),
                FAIL.flatMapCause(c -> mappedFailure, COUNTING), mappedFailure),
            arguments("flatMapCause success", OK.flatMapCause(c -> back), OK.flatMapCause(c -> back, COUNTING), ok),
            arguments("filter passes", OK.filter(v -> true, () -> mapped), OK.filter(v -> true, () -> mapped, COUNTING), ok),
            arguments("filter rejects", OK.filter(v -> false, () -> mapped),
                OK.filter(v -> false, () -> mapped, COUNTING), mappedFailure),
            arguments("filter failure", FAIL.filter(v -> false, () -> mapped),
                FAIL.filter(v -> false, () -> mapped, COUNTING), err),
            arguments("recoverAsync", FAIL.recoverAsync(c -> CompletableFuture.completedFuture("back")),
                FAIL.recoverAsync(c -> CompletableFuture.completedFuture("back"), COUNTING), back),
            arguments("recoverAsync success", OK.recoverAsync(c -> CompletableFuture.completedFuture("back")),
                OK.recoverAsync(c -> CompletableFuture.completedFuture("back"), COUNTING), ok),
            arguments("recoverWith", FAIL.recoverWith(c -> back), FAIL.recoverWith(c -> back, COUNTING), back),
            arguments("recoverWith success", OK.recoverWith(c -> back), OK.recoverWith(c -> back, COUNTING), ok),
            arguments("recoverWithAsync", FAIL.recoverWithAsync(c -> back.toAsync()),
                FAIL.recoverWithAsync(c -> back.toAsync(), COUNTING), back),
            arguments("recoverWithAsync success", OK.recoverWithAsync(c -> back.toAsync()),
                OK.recoverWithAsync(c -> back.toAsync(), COUNTING), ok));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("operations")
    void shouldMirrorOutcome(String name, AsyncOutcome<String> plain, AsyncOutcome<String> onExecutor,
                             Outcome<String> expected) {
        assertThat(plain.join(WAIT)).isEqualTo(expected);
        assertThat(onExecutor.join(WAIT)).isEqualTo(expected);
    }

    @Test
    void shouldRunNewOperationsOnTheGivenExecutor() {
        java.util.List<Runnable> calls = java.util.List.of(
            () -> FAIL.mapCause(c -> c, COUNTING),
            () -> FAIL.flatMapCause(Outcome::failure, COUNTING),
            () -> OK.filter(v -> true, () -> ERR, COUNTING),
            () -> FAIL.recoverAsync(c -> CompletableFuture.completedFuture("x"), COUNTING),
            () -> FAIL.recoverWith(Outcome::failure, COUNTING),
            () -> FAIL.recoverWithAsync(AsyncOutcome::failure, COUNTING));
        assertThat(calls).allSatisfy(call -> {
            int before = TASKS.get();
            call.run();
            assertThat(TASKS.get()).isEqualTo(before + 1);
        });
    }

    static Stream<Arguments> throwing() {
        IOException io = new IOException("io");
        return Stream.of(
            arguments("mapCause", FAIL.mapCause(c -> { throw io; }), io),
            arguments("flatMapCause", FAIL.flatMapCause(c -> { throw io; }), io),
            arguments("filter", OK.filter(v -> { throw io; }, () -> ERR), io),
            arguments("recoverAsync", FAIL.recoverAsync(c -> { throw io; }), io),
            arguments("recoverWith", FAIL.recoverWith(c -> { throw io; }), io),
            arguments("recoverWithAsync", FAIL.recoverWithAsync(c -> { throw io; }), io),
            arguments("recoverAsync failed future", FAIL.recoverAsync(c -> CompletableFuture.failedFuture(io)), io));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("throwing")
    void shouldReplaceCauseWithThrownException(String name, AsyncOutcome<String> result, IOException thrown) {
        assertThat(result.join(WAIT)).isEqualTo(Outcome.failure(Cause.of(thrown)));
    }

    @Test
    void shouldUseGivenAlternativeOnlyOnFailure() {
        AsyncOutcome.Promise<String> other = AsyncOutcome.promise();

        AsyncOutcome<String> replaced = FAIL.orElse(other.outcome());
        assertThat(OK.orElse(other.outcome()).join(WAIT)).isEqualTo(Outcome.success("ok"));
        assertThat(replaced.isDone()).isFalse();
        other.succeed("other");

        assertThat(replaced.join(WAIT)).isEqualTo(Outcome.success("other"));
        assertThatThrownBy(() -> OK.orElse((AsyncOutcome<String>) null))
            .isInstanceOf(NullPointerException.class).hasMessage("other must not be null");
    }

    @Test
    void shouldNarrowToTheSameInstance() {
        AsyncOutcome<Integer> ints = AsyncOutcome.success(42);

        AsyncOutcome<Number> numbers = AsyncOutcome.narrow(ints);

        assertThat((Object) numbers).isSameAs(ints);
        assertThatThrownBy(() -> AsyncOutcome.narrow(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldLiftOutcome() {
        Outcome<Integer> outcome = Outcome.success(42);
        AsyncOutcome<Number> lifted = AsyncOutcome.fromOutcome(outcome);

        assertThat(lifted.isDone()).isTrue();
        assertThat((Object) lifted.join()).isSameAs(outcome);
        assertThat(AsyncOutcome.fromOutcome(Outcome.failure(ERR)).join()).isEqualTo(Outcome.failure(ERR));
        assertThatThrownBy(() -> AsyncOutcome.fromOutcome(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldWrapFutureOfOutcome() {
        CompletableFuture<Outcome<String>> cf = new CompletableFuture<>();
        AsyncOutcome<String> ao = AsyncOutcome.fromCompletableFuture(cf);
        assertThat(ao.isDone()).isFalse();
        cf.complete(Outcome.failure(ERR));

        assertThat(ao.join(WAIT)).isEqualTo(Outcome.failure(ERR));
        assertThat(AsyncOutcome.fromCompletableFuture(OK.toCompletableFuture()).join(WAIT)).isEqualTo(Outcome.success("ok"));
        assertThatThrownBy(() -> AsyncOutcome.fromCompletableFuture(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldReportIsDone() {
        assertThat(OK.isDone()).isTrue();
        assertThat(FAIL.isDone()).isTrue();
        AsyncOutcome.Promise<String> promise = AsyncOutcome.promise();
        assertThat(promise.outcome().isDone()).isFalse();
        promise.fail(ERR);
        assertThat(promise.outcome().isDone()).isTrue();
    }

    // --- A7 ---

    @Test
    void shouldKeepOriginalCauseWhenSideEffectOnFailureThrows() {
        RuntimeException ex = new RuntimeException("x");
        Outcome<String> both = Outcome.failure(Cause.all(ERR, Cause.of(ex)));

        assertThat(FAIL.peekCause(c -> { throw ex; }).join(WAIT)).isEqualTo(both);
        assertThat(FAIL.peekCause(c -> { throw ex; }, COUNTING).join(WAIT)).isEqualTo(both);
        assertThat(FAIL.tap(v -> { }, c -> { throw ex; }).join(WAIT)).isEqualTo(both);
        assertThat(FAIL.tap(v -> { }, c -> { throw ex; }, COUNTING).join(WAIT)).isEqualTo(both);
        assertThat(OK.tap(v -> { throw ex; }, c -> { }).join(WAIT)).isEqualTo(Outcome.failure(Cause.of(ex)));
        assertThat(OK.peek(v -> { throw ex; }).join(WAIT)).isEqualTo(Outcome.failure(Cause.of(ex)));
    }

    @Test
    void shouldCaptureExceptionsInFold() {
        IOException io = new IOException("io");

        assertThat(OK.<String>fold(c -> "f", v -> { throw io; }).join(WAIT)).isEqualTo(Outcome.failure(Cause.of(io)));
        assertThat(FAIL.<String>fold(c -> { throw io; }, v -> v, COUNTING).join(WAIT))
            .isEqualTo(Outcome.failure(Cause.of(io)));
    }

    // --- A8 ---

    @Test
    void shouldCompletePromiseOnce() {
        AsyncOutcome.Promise<String> promise = AsyncOutcome.promise();
        AsyncOutcome<String> outcome = promise.outcome();
        AsyncOutcome<String> derived = outcome.map(v -> v + "!");

        assertThat(promise.succeed("first")).isTrue();
        assertThat(promise.succeed("second")).isFalse();
        assertThat(promise.fail(ERR)).isFalse();

        assertThat(promise.outcome()).isSameAs(outcome);
        assertThat(outcome.join(WAIT)).isEqualTo(Outcome.success("first"));
        assertThat(derived.join(WAIT)).isEqualTo(Outcome.success("first!"));
    }

    @Test
    void shouldFailPromise() {
        AsyncOutcome.Promise<String> promise = AsyncOutcome.promise();

        assertThatThrownBy(() -> promise.fail(null))
            .isInstanceOf(NullPointerException.class).hasMessage("cause must not be null");
        assertThat(promise.outcome().isDone()).isFalse();
        assertThat(promise.fail(ERR)).isTrue();
        assertThat(promise.succeed("late")).isFalse();
        assertThatThrownBy(() -> promise.fail(null)).isInstanceOf(NullPointerException.class);

        assertThat(promise.outcome().join(WAIT).causeOption().get()).isSameAs(ERR);
    }

    @Test
    void shouldAcceptNullSuccessInPromise() {
        AsyncOutcome.Promise<String> promise = AsyncOutcome.promise();

        assertThat(promise.succeed(null)).isTrue();
        assertThat(promise.succeed("late")).isFalse();

        assertThat(promise.outcome().join(WAIT)).isEqualTo(Outcome.success(null));
    }

    @Test
    void shouldNotCompletePromiseThroughTheReturnedFuture() {
        AsyncOutcome.Promise<String> promise = AsyncOutcome.promise();

        promise.outcome().toCompletableFuture().cancel(true);

        assertThat(promise.succeed("real")).isTrue();
        assertThat(promise.outcome().join(WAIT)).isEqualTo(Outcome.success("real"));
    }

    @Test
    void shouldLetExactlyOneOfManyThreadsCompletePromise() throws Exception {
        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CyclicBarrier barrier = new CyclicBarrier(threads);
            for (int round = 0; round < 200; round++) {
                AsyncOutcome.Promise<Integer> promise = AsyncOutcome.promise();
                ArrayList<Future<Boolean>> completions = new ArrayList<>();
                for (int i = 0; i < threads; i++) {
                    int id = i;
                    completions.add(pool.submit(() -> {
                        barrier.await(10, TimeUnit.SECONDS);
                        return id % 2 == 0 ? promise.succeed(id) : promise.fail(Cause.of("id" + id));
                    }));
                }
                ArrayList<Integer> winners = new ArrayList<>();
                for (int i = 0; i < threads; i++) {
                    if (completions.get(i).get(10, TimeUnit.SECONDS)) winners.add(i);
                }

                assertThat(winners).hasSize(1);
                int winner = winners.get(0);
                assertThat(promise.outcome().join(WAIT)).isEqualTo(
                    winner % 2 == 0 ? Outcome.success(winner) : Outcome.failure(Cause.of("id" + winner)));
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // --- A10 ---

    static Stream<Arguments> fatal() {
        OutOfMemoryError oom = new OutOfMemoryError("test");
        return Stream.of(
            arguments("supply", AsyncOutcome.<String>supply(() -> { throw oom; }, COUNTING), oom),
            arguments("supplyOutcome", AsyncOutcome.<String>supplyOutcome(() -> { throw oom; }, COUNTING), oom),
            arguments("map", OK.<String>map(v -> { throw oom; }), oom),
            arguments("map executor", OK.<String>map(v -> { throw oom; }, COUNTING), oom),
            arguments("flatMap", OK.<String>flatMap(v -> { throw oom; }), oom),
            arguments("mapAsync", OK.<String>mapAsync(v -> { throw oom; }), oom),
            arguments("flatMapAsync", OK.<String>flatMapAsync(v -> { throw oom; }), oom),
            arguments("filter", OK.filter(v -> { throw oom; }, () -> ERR), oom),
            arguments("peek", OK.peek(v -> { throw oom; }), oom),
            arguments("fold", OK.<String>fold(c -> "f", v -> { throw oom; }), oom),
            arguments("mapCause", FAIL.mapCause(c -> { throw oom; }), oom),
            arguments("recover", FAIL.recover(c -> { throw oom; }), oom),
            arguments("recoverWith", FAIL.recoverWith(c -> { throw oom; }), oom),
            arguments("recoverWithAsync", FAIL.recoverWithAsync(c -> { throw oom; }), oom),
            arguments("orElse", FAIL.orElse(() -> { throw oom; }), oom));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("fatal")
    void shouldCaptureFatalErrorThatOutcomeRethrows(String name, AsyncOutcome<String> result, OutOfMemoryError oom) {
        assertThat(result.join(WAIT)).isEqualTo(Outcome.failure(Cause.of(oom)));
        assertThatThrownBy(() -> Outcome.success("x").map(v -> { throw oom; })).isSameAs(oom);
    }

    @Test
    void shouldKeepOriginalCauseWhenSideEffectThrowsFatalError() {
        OutOfMemoryError oom = new OutOfMemoryError("test");

        assertThat(FAIL.peekCause(c -> { throw oom; }).join(WAIT))
            .isEqualTo(Outcome.failure(Cause.all(ERR, Cause.of(oom))));
    }
}
