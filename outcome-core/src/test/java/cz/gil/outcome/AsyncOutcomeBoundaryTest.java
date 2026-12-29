package cz.gil.outcome;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** The boundary with CompletableFuture code: toValueFuture, Cause.toThrowable and supplyAsync. */
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class AsyncOutcomeBoundaryTest {

    private static final Duration WAIT = Duration.ofSeconds(10);
    private static final IOException IO = new IOException("disk full");
    private static final Executor DIRECT = Runnable::run;

    // --- Cause.toThrowable ---

    @Test
    void shouldReturnOriginalExceptionOfCause() {
        assertThat(Cause.of(IO).toThrowable()).isSameAs(IO);
        assertThat(Cause.of("other text", IO).toThrowable()).isSameAs(IO);
    }

    @Test
    void shouldWrapCauseWithoutException() {
        Cause text = Cause.of("not found");
        Cause composite = Cause.all(Cause.of(IO), text);
        assertThat(text.toThrowable()).isInstanceOfSatisfying(CauseException.class,
            e -> assertThat(e.cause()).isSameAs(text));
        assertThat(composite.toThrowable()).isInstanceOfSatisfying(CauseException.class,
            e -> assertThat(e.cause()).isSameAs(composite));
    }

    // --- toValueFuture ---

    @Test
    void shouldCompleteValueFutureWithValue() {
        assertThat(AsyncOutcome.success("ok").toValueFuture().join()).isEqualTo("ok");
        assertThat(AsyncOutcome.success(null).toValueFuture().join()).isNull();
    }

    @Test
    void shouldCompleteValueFutureWithOriginalException() {
        CompletableFuture<String> future = AsyncOutcome.<String>failure(Cause.of(IO)).toValueFuture();
        assertThat(future).isCompletedExceptionally();
        assertThatThrownBy(future::get).isInstanceOf(ExecutionException.class).cause().isSameAs(IO);
        assertThatThrownBy(future::join).isInstanceOf(CompletionException.class).cause().isSameAs(IO);
        AtomicReference<Throwable> seen = new AtomicReference<>();
        future.whenComplete((value, thrown) -> seen.set(thrown));
        assertThat(seen.get()).isInstanceOf(CompletionException.class).cause().isSameAs(IO);
    }

    @Test
    void shouldCompleteValueFutureWithCauseExceptionForTextCause() {
        Cause text = Cause.of("not found");
        assertThatThrownBy(AsyncOutcome.failure(text).toValueFuture()::get)
            .cause().isInstanceOfSatisfying(CauseException.class, e -> assertThat(e.cause()).isSameAs(text));
    }

    @Test
    void shouldCompleteValueFutureLater() {
        AsyncOutcome.Promise<String> ok = AsyncOutcome.promise();
        AsyncOutcome.Promise<String> failing = AsyncOutcome.promise();
        CompletableFuture<String> value = ok.outcome().toValueFuture();
        CompletableFuture<String> failed = failing.outcome().toValueFuture();
        assertThat(value).isNotDone();
        ok.succeed("late");
        failing.fail(Cause.of(IO));
        assertThat(value.join()).isEqualTo("late");
        assertThatThrownBy(failed::get).cause().isSameAs(IO);
    }

    @Test
    void shouldRoundTripThroughValueFuture() {
        Outcome<String> failure = Outcome.failure(Cause.of(IO));
        assertThat(AsyncOutcome.of(failure.toAsync().toValueFuture()).join(WAIT)).isEqualTo(failure);
        Cause text = Cause.of("not found");
        assertThat(AsyncOutcome.of(AsyncOutcome.failure(text).toValueFuture()).join(WAIT))
            .isEqualTo(Outcome.failure(text));
    }

    @Test
    void shouldPassOnCancellationOfSource() {
        CompletableFuture<String> source = new CompletableFuture<>();
        CompletableFuture<String> future = AsyncOutcome.of(source).toValueFuture();
        source.cancel(true);
        assertThatThrownBy(future::get).hasRootCauseInstanceOf(CancellationException.class);
    }

    @Test
    void shouldNotAffectOutcomeWhenValueFutureIsCompletedOrCancelled() {
        AsyncOutcome.Promise<String> promise = AsyncOutcome.promise();
        promise.outcome().toValueFuture().cancel(true);
        promise.outcome().toValueFuture().complete("foreign");
        assertThat(promise.outcome().isDone()).isFalse();
        promise.succeed("own");
        assertThat(promise.outcome().join(WAIT)).isEqualTo(Outcome.success("own"));
    }

    // --- supplyAsync ---

    @Test
    void shouldFlattenSuppliedAsyncOutcome() {
        AtomicInteger tasks = new AtomicInteger();
        Executor counting = task -> {
            tasks.incrementAndGet();
            task.run();
        };
        Cause text = Cause.of("not found");
        AsyncOutcome<Number> widened = AsyncOutcome.supplyAsync(() -> AsyncOutcome.success(1), counting);
        assertThat(widened.join(WAIT)).isEqualTo(Outcome.success(1));
        assertThat(AsyncOutcome.supplyAsync(() -> AsyncOutcome.failure(text), counting).join(WAIT))
            .isEqualTo(Outcome.failure(text));
        assertThat(tasks).hasValue(2);
    }

    @Test
    void shouldNotHoldExecutorThreadUntilSuppliedOutcomeCompletes() {
        AsyncOutcome.Promise<String> promise = AsyncOutcome.promise();
        AsyncOutcome<String> result = AsyncOutcome.supplyAsync(promise::outcome, DIRECT);
        assertThat(result.isDone()).isFalse();
        promise.succeed("late");
        assertThat(result.join(WAIT)).isEqualTo(Outcome.success("late"));
    }

    @Test
    void shouldCaptureWhatSupplierThrows() {
        OutOfMemoryError oom = new OutOfMemoryError("test");
        assertThat(AsyncOutcome.<String>supplyAsync(() -> { throw IO; }, DIRECT).join(WAIT))
            .isEqualTo(Outcome.failure(Cause.of(IO)));
        assertThat(AsyncOutcome.<String>supplyAsync(() -> { throw oom; }, DIRECT).join(WAIT))
            .isEqualTo(Outcome.failure(Cause.of(oom)));
    }

    @Test
    void shouldFailWhenSupplierReturnsNull() {
        Outcome<String> result = AsyncOutcome.<String>supplyAsync(() -> null, DIRECT).join(WAIT);
        assertThat(result.causeOption().get().exception()).get().isInstanceOf(NullPointerException.class);
        assertThat(result.causeOption().get().message()).isEqualTo("supplier returned null AsyncOutcome");
    }

    @Test
    void shouldFailWhenExecutorRejects() {
        RejectedExecutionException rejection = new RejectedExecutionException("full");
        Executor full = task -> { throw rejection; };
        assertThat(AsyncOutcome.supplyAsync(() -> AsyncOutcome.success("x"), full).join(WAIT))
            .isEqualTo(Outcome.failure(Cause.of(rejection)));
    }

    @Test
    void shouldRejectNullArguments() {
        assertThatThrownBy(() -> AsyncOutcome.supplyAsync(null, DIRECT))
            .isInstanceOf(NullPointerException.class).hasMessage("supplier must not be null");
        assertThatThrownBy(() -> AsyncOutcome.supplyAsync(() -> AsyncOutcome.success("x"), null))
            .isInstanceOf(NullPointerException.class).hasMessage("executor must not be null");
    }
}
