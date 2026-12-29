package cz.gil.outcome;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.io.IOException;
import java.lang.module.ModuleDescriptor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Stream;

import io.vavr.collection.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Whatever the inputs do, the result is an Outcome. */
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class AsyncOutcomeNormalisationTest {

    private static final Duration WAIT = Duration.ofSeconds(10);
    private static final Duration HUGE = Duration.ofSeconds(Long.MAX_VALUE);
    private static final Executor DIRECT = Runnable::run;
    private static final Cause ERR = Cause.of("err");

    static Throwable exceptionOf(AsyncOutcome<?> ao) {
        Outcome<?> outcome = ao.join(WAIT);
        assertThat(outcome.isFailure()).as("expected a failure: %s", outcome).isTrue();
        return outcome.causeOption().get().exception()
            .orElseThrow(() -> new AssertionError("cause without an exception: " + outcome));
    }

    // --- rejected executor, every public method that takes one ---

    /** Every public method with an Executor parameter, found by reflection, so none can be forgotten. */
    static Stream<Method> executorMethods() {
        return Stream.concat(
                Arrays.stream(AsyncOutcome.class.getDeclaredMethods()),
                Arrays.stream(Outcome.class.getDeclaredMethods()))
            .filter(m -> Modifier.isPublic(m.getModifiers()) && !m.isSynthetic())
            .filter(m -> Arrays.asList(m.getParameterTypes()).contains(Executor.class));
    }

    @Test
    void shouldFindTheExecutorMethods() {
        assertThat(executorMethods().map(Method::getName).distinct()).containsExactlyInAnyOrder(
            "supply", "supplyOutcome", "supplyAsyncOutcome", "map", "mapAsync", "flatMap", "flatMapAsync", "mapCause", "flatMapCause",
            "filter", "peek", "peekCause", "tap", "recover", "recoverAsync", "recoverWith", "recoverWithAsync",
            "orElse", "fold", "toAsync");
    }

    @ParameterizedTest
    @MethodSource("executorMethods")
    void shouldBeFailureWhenExecutorRejectsAtOnce(Method method) throws Exception {
        for (Outcome<String> source : java.util.List.of(Outcome.success("v"), Outcome.<String>failure(ERR))) {
            RejectedExecutionException rejection = new RejectedExecutionException("full");
            Object target = method.getDeclaringClass() == Outcome.class ? source : source.toAsync();

            AsyncOutcome<?> result = invoke(method, target, r -> { throw rejection; });

            boolean hasSource = target instanceof AsyncOutcome<?> && !Modifier.isStatic(method.getModifiers());
            assertThat(result.join().causeOption().get())
                .isEqualTo(rejected(hasSource ? source : Outcome.success("no source"), rejection));
            assertThat(result.toCompletableFuture()).isCompleted();
        }
    }

    @ParameterizedTest
    @MethodSource("executorMethods")
    void shouldBeFailureWhenExecutorRejectsAfterSourceCompletes(Method method) throws Exception {
        if (Modifier.isStatic(method.getModifiers()) || method.getDeclaringClass() == Outcome.class) {
            return; // no source to wait for, the executor is used at once
        }
        for (Outcome<String> source : java.util.List.of(Outcome.success("v"), Outcome.<String>failure(ERR))) {
            RejectedExecutionException rejection = new RejectedExecutionException("full");
            CompletableFuture<Outcome<String>> pending = new CompletableFuture<>();

            AsyncOutcome<?> result = invoke(method, AsyncOutcome.fromCompletableFuture(pending), r -> { throw rejection; });
            assertThat(result.isDone()).isFalse();
            pending.complete(source);

            assertThat(result.join().causeOption().get()).isEqualTo(rejected(source, rejection));
        }
    }

    /** The cause of a rejected step: a failed source keeps its own cause in front of the rejection. */
    private static Cause rejected(Outcome<String> source, RejectedExecutionException rejection) {
        return source.isFailure() ? Cause.all(ERR, Cause.of(rejection)) : Cause.of(rejection);
    }

    @ParameterizedTest
    @MethodSource("executorMethods")
    void shouldRejectNullExecutor(Method method) {
        Object target = method.getDeclaringClass() == Outcome.class ? Outcome.success("v") : AsyncOutcome.success("v");

        assertThatThrownBy(() -> invoke(method, target, null))
            .isInstanceOf(NullPointerException.class).hasMessage("executor must not be null");
    }

    private static AsyncOutcome<?> invoke(Method method, Object target, Executor executor) throws Exception {
        Object[] args = Arrays.stream(method.getParameterTypes())
            .map(type -> type == Executor.class ? executor : neverCalled(type)).toArray();
        try {
            return (AsyncOutcome<?>) method.invoke(target, args);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException thrown) throw thrown;
            throw e;
        }
    }

    private static Object neverCalled(Class<?> type) {
        AssertionError called = new AssertionError("user function called although the task was rejected");
        if (type == Outcome.CheckedFunction.class) return (Outcome.CheckedFunction<Object, Object>) x -> { throw called; };
        if (type == Outcome.CheckedConsumer.class) return (Outcome.CheckedConsumer<Object>) x -> { throw called; };
        if (type == Outcome.CheckedPredicate.class) return (Outcome.CheckedPredicate<Object>) x -> { throw called; };
        if (type == Outcome.CheckedSupplier.class) return (Outcome.CheckedSupplier<Object>) () -> { throw called; };
        if (type == Supplier.class) return (Supplier<Object>) () -> { throw called; };
        throw new AssertionError("add an argument for the parameter type " + type);
    }

    @Test
    void shouldBeFailureWhenRealExecutorIsShutDown() {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        pool.shutdown();

        assertThat(exceptionOf(AsyncOutcome.supply(() -> "x", pool))).isInstanceOf(RejectedExecutionException.class);
        assertThat(exceptionOf(AsyncOutcome.success("x").map(v -> v, pool)))
            .isInstanceOf(RejectedExecutionException.class);
    }

    // --- null results ---

    static Stream<Arguments> nullResults() {
        AsyncOutcome<String> ok = AsyncOutcome.success("ok");
        AsyncOutcome<String> fail = AsyncOutcome.failure(ERR);
        CompletableFuture<String> broken = CompletableFuture.failedFuture(new IOException("io"));
        return Stream.of(
            arguments("flatMap", ok.flatMap(v -> null), "mapper returned null Outcome"),
            arguments("flatMap executor", ok.flatMap(v -> null, DIRECT), "mapper returned null Outcome"),
            arguments("mapAsync", ok.mapAsync(v -> null), "mapper returned null CompletableFuture"),
            arguments("mapAsync executor", ok.mapAsync(v -> null, DIRECT), "mapper returned null CompletableFuture"),
            arguments("flatMapAsync", ok.flatMapAsync(v -> null), "mapper returned null AsyncOutcome"),
            arguments("flatMapAsync executor", ok.flatMapAsync(v -> null, DIRECT), "mapper returned null AsyncOutcome"),
            arguments("filter", ok.filter(v -> false, () -> null), "causeSupplier returned null Cause"),
            arguments("filter executor", ok.filter(v -> false, () -> null, DIRECT), "causeSupplier returned null Cause"),
            arguments("mapCause", fail.mapCause(c -> null), "mapper returned null Cause"),
            arguments("mapCause executor", fail.mapCause(c -> null, DIRECT), "mapper returned null Cause"),
            arguments("flatMapCause", fail.flatMapCause(c -> null), "mapper returned null Outcome"),
            arguments("flatMapCause executor", fail.flatMapCause(c -> null, DIRECT), "mapper returned null Outcome"),
            arguments("recoverAsync", fail.recoverAsync(c -> null), "mapper returned null CompletableFuture"),
            arguments("recoverAsync executor", fail.recoverAsync(c -> null, DIRECT), "mapper returned null CompletableFuture"),
            arguments("recoverWith", fail.recoverWith(c -> null), "mapper returned null Outcome"),
            arguments("recoverWith executor", fail.recoverWith(c -> null, DIRECT), "mapper returned null Outcome"),
            arguments("recoverWithAsync", fail.recoverWithAsync(c -> null), "mapper returned null AsyncOutcome"),
            arguments("recoverWithAsync executor", fail.recoverWithAsync(c -> null, DIRECT), "mapper returned null AsyncOutcome"),
            arguments("orElse", fail.orElse(() -> null), "supplier returned null AsyncOutcome"),
            arguments("orElse executor", fail.orElse(() -> null, DIRECT), "supplier returned null AsyncOutcome"),
            arguments("supplyOutcome", AsyncOutcome.supplyOutcome(() -> null, DIRECT), "supplier returned null Outcome"),
            arguments("errorMapper", AsyncOutcome.of(broken, t -> null), "errorMapper returned null Cause"),
            arguments("fromCompletableFuture",
                AsyncOutcome.<String>fromCompletableFuture(CompletableFuture.completedFuture(null)),
                "future completed with null Outcome"),
            arguments("traverse", AsyncOutcome.<Integer, String>traverse(List.of(1), i -> null),
                "mapper returned null AsyncOutcome"),
            arguments("traverseAccumulating", AsyncOutcome.<Integer, String>traverseAccumulating(List.of(1), i -> null),
                "mapper returned null AsyncOutcome"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("nullResults")
    void shouldBeFailureNamingWhatWasNull(String operation, AsyncOutcome<?> result, String message) {
        assertThat(exceptionOf(result)).isInstanceOf(NullPointerException.class).hasMessage(message);
        assertThat(result.toCompletableFuture()).isCompletedWithValueMatching(Outcome::isFailure);
    }

    @Test
    void shouldAcceptNullWhereAValueIsExpected() {
        Outcome<String> nullSuccess = Outcome.success(null);

        assertThat(AsyncOutcome.success("x").<String>map(v -> null).join(WAIT)).isEqualTo(nullSuccess);
        assertThat(AsyncOutcome.<String>failure(ERR).recover(c -> null).join(WAIT)).isEqualTo(nullSuccess);
        assertThat(AsyncOutcome.success("x").<String>fold(c -> "f", v -> null).join(WAIT)).isEqualTo(nullSuccess);
        assertThat(AsyncOutcome.<String>supply(() -> null, DIRECT).join(WAIT)).isEqualTo(nullSuccess);
        assertThat(AsyncOutcome.success("x").<String>mapAsync(v -> CompletableFuture.completedFuture(null)).join(WAIT))
            .isEqualTo(nullSuccess);
    }

    @Test
    void shouldCaptureThrowableWhoseMessageThrows() {
        class Broken extends RuntimeException {
            @Override public String getMessage() { throw new IllegalStateException("no message"); }
        }
        Broken broken = new Broken();

        assertThat(exceptionOf(AsyncOutcome.supply(() -> { throw broken; }, DIRECT))).isSameAs(broken);
        assertThat(exceptionOf(AsyncOutcome.of(CompletableFuture.failedFuture(broken)))).isSameAs(broken);
    }

    @Test
    void shouldCaptureAnythingAnExecutorThrows() {
        for (Throwable thrown : java.util.List.of(new IllegalStateException("closed"), new LinkageError("gone"))) {
            Executor broken = task -> {
                if (thrown instanceof Error error) throw error;
                throw (RuntimeException) thrown;
            };

            assertThat(exceptionOf(AsyncOutcome.supply(() -> "x", broken))).isSameAs(thrown);
            assertThat(exceptionOf(AsyncOutcome.supplyOutcome(() -> Outcome.success("x"), broken))).isSameAs(thrown);
            assertThat(exceptionOf(Outcome.success("x").toAsync(broken))).isSameAs(thrown);
            assertThat(exceptionOf(AsyncOutcome.success("x").map(v -> v, broken))).isSameAs(thrown);
            assertThat(exceptionOf(AsyncOutcome.success("x").flatMapAsync(AsyncOutcome::success, broken))).isSameAs(thrown);
        }
    }

    // --- the internal future does not leak ---

    @Test
    void shouldNotBeAffectedByWhatACallerDoesToTheReturnedFuture() {
        CompletableFuture<String> source = new CompletableFuture<>();
        AsyncOutcome<String> ao = AsyncOutcome.of(source);
        AsyncOutcome<String> derived = ao.map(v -> v + "!");

        assertThat(ao.toCompletableFuture().cancel(true)).isTrue();
        assertThat(ao.toCompletableFuture().complete(Outcome.success("forged"))).isTrue();
        assertThat(ao.toCompletableFuture().completeExceptionally(new IOException("forged"))).isTrue();
        ao.toCompletableFuture().obtrudeValue(null);
        ao.toCompletionStage().toCompletableFuture().cancel(true);
        assertThat(ao.isDone()).isFalse();
        assertThat(derived.isDone()).isFalse();
        assertThat(source).isNotDone();
        source.complete("real");

        assertThat(ao.join(WAIT)).isEqualTo(Outcome.success("real"));
        assertThat(derived.join(WAIT)).isEqualTo(Outcome.success("real!"));
        ao.toCompletableFuture().obtrudeException(new IOException("forged"));
        assertThat(ao.join()).isEqualTo(Outcome.success("real"));
        assertThat(ao.toCompletableFuture().join()).isEqualTo(Outcome.success("real"));
    }

    // --- unwrapping, cancellation of a source ---

    @Test
    void shouldUnwrapNestedWrappersOfAFailedFuture() {
        IOException io = new IOException("io");
        Throwable nested = new CompletionException(new ExecutionException(new CompletionException(io)));

        assertThat(exceptionOf(AsyncOutcome.of(CompletableFuture.failedFuture(nested)))).isSameAs(io);
        assertThat(exceptionOf(AsyncOutcome.fromCompletableFuture(CompletableFuture.failedFuture(nested)))).isSameAs(io);
        assertThat(exceptionOf(AsyncOutcome.success(1).mapAsync(v -> CompletableFuture.failedFuture(nested)))).isSameAs(io);
        assertThat(exceptionOf(AsyncOutcome.failure(ERR).recoverAsync(c -> CompletableFuture.failedFuture(nested))))
            .isSameAs(io);
    }

    @Test
    void shouldKeepWrapperThatHasNoCause() {
        CompletionException noCause = new CompletionException("text", null);

        assertThat(exceptionOf(AsyncOutcome.of(CompletableFuture.failedFuture(noCause)))).isSameAs(noCause);
        assertThat(exceptionOf(AsyncOutcome.of(CompletableFuture.failedFuture(new ExecutionException(noCause)))))
            .isSameAs(noCause);
    }

    /** Whatever the wrapper does, the result is an Outcome and the completing thread returns. */
    @ParameterizedTest(name = "cyclic {0}, completed before {1}")
    @CsvSource({"true, true", "true, false", "false, true", "false, false"})
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void shouldSurviveAWrapperWhoseCauseThrowsOrIsCyclic(boolean isCyclic, boolean before) {
        class Wrapper extends CompletionException {
            Wrapper(String message) { super(message); }
        }
        Wrapper throwing = new Wrapper("throws") {
            @Override public synchronized Throwable getCause() { throw new IllegalStateException("getCause"); }
        };
        Wrapper cyclic = new Wrapper("outer");
        // three in the circle: with two, a limit of even length would end on the outermost by chance
        cyclic.initCause(new ExecutionException("inner", new ExecutionException("innermost", cyclic)));
        Wrapper wrapper = isCyclic ? cyclic : throwing;
        CompletableFuture<String> source = new CompletableFuture<>();
        CompletableFuture<Outcome<String>> outcomes = new CompletableFuture<>();
        Runnable complete = () -> {
            source.completeExceptionally(wrapper);
            outcomes.completeExceptionally(wrapper);
        };
        if (before) complete.run();
        AtomicReference<Throwable> seen = new AtomicReference<>();
        java.util.List<AsyncOutcome<String>> results = java.util.List.of(
            AsyncOutcome.of(source),
            AsyncOutcome.fromCompletableFuture(outcomes),
            AsyncOutcome.of(source, t -> { seen.set(t); return Cause.of("mapped", t); }));
        if (!before) complete.run();

        for (AsyncOutcome<String> result : results) {
            assertThat(exceptionOf(result) == wrapper).isTrue(); // no AssertJ printing of a cyclic throwable
        }
        assertThat(seen.get() == wrapper).isTrue();
    }

    @Test
    void shouldSurviveACauseExceptionThatDoesNotCarryACause() {
        CauseException empty = new CauseException(ERR) {
            @Override public Cause cause() { return null; }
        };

        assertThat(exceptionOf(AsyncOutcome.of(CompletableFuture.failedFuture(empty)))).isSameAs(empty);
    }

    @Test
    void shouldUnwrapManyWrappers() {
        IOException io = new IOException("io");
        Throwable nested = io;
        for (int i = 0; i < 100; i++) {
            nested = new ExecutionException("level " + i, nested);
        }

        assertThat(exceptionOf(AsyncOutcome.of(CompletableFuture.failedFuture(nested)))).isSameAs(io);
    }

    @Test
    void shouldGiveUnwrappedThrowableToErrorMapper() {
        IOException io = new IOException("io");
        AtomicReference<Throwable> seen = new AtomicReference<>();
        CompletableFuture<String> derived = CompletableFuture.<String>failedFuture(io).thenApply(v -> v);

        Outcome<String> result = AsyncOutcome.of(derived, t -> { seen.set(t); return ERR; }).join(WAIT);

        assertThat(seen.get()).isSameAs(io);
        assertThat(result).isEqualTo(Outcome.failure(ERR));
    }

    @Test
    void shouldCaptureExceptionOfErrorMapper() {
        IllegalStateException thrown = new IllegalStateException("mapper");

        assertThat(exceptionOf(AsyncOutcome.of(
            CompletableFuture.failedFuture(new IOException("io")), t -> { throw thrown; }))).isSameAs(thrown);
    }

    @Test
    void shouldRestoreCarriedCauseFromAWrappedCauseException() {
        Throwable nested = new CompletionException(new ExecutionException(ERR.toException()));

        assertThat(AsyncOutcome.of(CompletableFuture.failedFuture(nested)).join(WAIT).causeOption().get()).isSameAs(ERR);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldBeFailureWithCancellationWhenSourceIsCancelled(boolean before) {
        CompletableFuture<String> source = new CompletableFuture<>();
        CompletableFuture<Outcome<String>> outcomes = new CompletableFuture<>();
        CompletableFuture<String> stage = source.thenApply(v -> v);
        if (before) {
            source.cancel(true);
            outcomes.cancel(true);
        }
        java.util.List<AsyncOutcome<String>> results = java.util.List.of(
            AsyncOutcome.of(source),
            AsyncOutcome.of(stage),
            AsyncOutcome.of(source, Cause::of),
            AsyncOutcome.fromCompletableFuture(outcomes),
            AsyncOutcome.success("x").mapAsync(v -> source),
            AsyncOutcome.<String>failure(ERR).recoverAsync(c -> source),
            AsyncOutcome.of(source).timeout(WAIT, ERR));
        if (!before) {
            source.cancel(true);
            outcomes.cancel(true);
        }

        assertThat(results).allSatisfy(result -> {
            assertThat(exceptionOf(result)).isInstanceOf(CancellationException.class);
            assertThat(result.join().isFailure()).isTrue();
        });
    }

    // --- cancellation stays off the source ---

    @Test
    void shouldNotCancelTheSource() {
        CompletableFuture<String> source = new CompletableFuture<>();
        AsyncOutcome<String> ao = AsyncOutcome.of(source);

        ao.toCompletableFuture().cancel(true);
        ao.timeout(Duration.ZERO, ERR).join(WAIT);
        AsyncOutcome.zip(ao, AsyncOutcome.failure(ERR)).join(WAIT);

        assertThat(source).isNotDone();
    }

    // --- durations ---

    @Test
    void shouldNotWaitInJoinWithZeroOrNegativeDuration() {
        AsyncOutcome<String> pending = AsyncOutcome.<String>promise().outcome();
        for (Duration none : java.util.List.of(Duration.ZERO, Duration.ofSeconds(-5), Duration.ofSeconds(Long.MIN_VALUE))) {
            assertThat(pending.join(none)).isEqualTo(Outcome.failure(Cause.of("Timeout after " + none)));
            assertThat(AsyncOutcome.success("done").join(none)).isEqualTo(Outcome.success("done"));
        }
    }

    @Test
    void shouldWaitForSubMillisecondJoinDuration() {
        AsyncOutcome<String> pending = AsyncOutcome.<String>promise().outcome();
        Duration nano = Duration.ofNanos(1);
        assertThat(pending.join(nano)).isEqualTo(Outcome.failure(Cause.of("Timeout after " + nano)));

        long start = System.nanoTime();
        assertThat(pending.join(Duration.ofNanos(900_000)).isFailure()).isTrue();
        assertThat(System.nanoTime() - start).isGreaterThanOrEqualTo(900_000L);
    }

    @Test
    void shouldAcceptHugeDurationInJoin() {
        assertThat(AsyncOutcome.success("done").join(HUGE)).isEqualTo(Outcome.success("done"));

        CompletableFuture<String> later = new CompletableFuture<>();
        CompletableFuture.delayedExecutor(50, TimeUnit.MILLISECONDS).execute(() -> later.complete("late"));
        assertThat(AsyncOutcome.of(later).join(HUGE)).isEqualTo(Outcome.success("late"));
    }

    @Test
    void shouldRejectNullJoinDuration() {
        assertThatThrownBy(() -> AsyncOutcome.success("x").join(null))
            .isInstanceOf(NullPointerException.class).hasMessage("timeout must not be null");
    }

    @Test
    void shouldBeFailureAndKeepInterruptFlagWhenJoinIsInterrupted() {
        Thread.currentThread().interrupt();

        Outcome<String> result = AsyncOutcome.<String>promise().outcome().join(WAIT);

        assertThat(Thread.interrupted()).isTrue();
        assertThat(result.causeOption().get().exception().get()).isInstanceOf(InterruptedException.class);
    }

    @Test
    void shouldAcceptZeroAndTinyTimeout() {
        for (Duration tiny : java.util.List.of(Duration.ZERO, Duration.ofNanos(1))) {
            assertThat(AsyncOutcome.<String>promise().outcome().timeout(tiny, ERR).join(WAIT))
                .isEqualTo(Outcome.failure(ERR));
            assertThat(AsyncOutcome.success("done").timeout(tiny, ERR).join(WAIT)).isEqualTo(Outcome.success("done"));
        }
    }

    @Test
    void shouldNotCompleteTheOriginalWhenATimeoutExpires() {
        AsyncOutcome.Promise<String> promise = AsyncOutcome.promise();
        AsyncOutcome<String> original = promise.outcome();

        assertThat(original.timeout(Duration.ofMillis(1), ERR).join(WAIT)).isEqualTo(Outcome.failure(ERR));

        assertThat(original.isDone()).isFalse();
        assertThat(promise.succeed("late")).isTrue();
        assertThat(original.join(WAIT)).isEqualTo(Outcome.success("late"));
    }

    /** Repeated, because a timeout cut to 1 ms can still fire later than 1.9 ms on a busy machine. */
    @Test
    void shouldNotTruncateTheTimeoutToMilliseconds() {
        AsyncOutcome<String> pending = AsyncOutcome.<String>promise().outcome();
        Duration timeout = Duration.ofNanos(1_900_000);
        for (int i = 0; i < 200; i++) {
            long start = System.nanoTime();
            assertThat(pending.timeout(timeout, ERR).join(WAIT)).isEqualTo(Outcome.failure(ERR));
            assertThat(System.nanoTime() - start).isGreaterThanOrEqualTo(timeout.toNanos());
        }
    }

    @Test
    void shouldAcceptHugeTimeout() {
        AsyncOutcome.Promise<String> promise = AsyncOutcome.promise();
        AsyncOutcome<String> bounded = promise.outcome().timeout(HUGE, ERR);

        assertThat(bounded.join(Duration.ofMillis(50)).causeOption().get().message()).startsWith("Timeout after");
        promise.succeed("late");

        assertThat(bounded.join(WAIT)).isEqualTo(Outcome.success("late"));
    }

    @Test
    void shouldRejectNegativeTimeout() {
        assertThatThrownBy(() -> AsyncOutcome.success("x").timeout(Duration.ofNanos(-1), ERR))
            .isInstanceOf(IllegalArgumentException.class);
    }

    // --- module dependencies ---

    @Test
    void shouldRequireNothingButVavr() throws IOException {
        try (var in = Files.newInputStream(Path.of("target/classes/module-info.class"))) {
            assertThat(ModuleDescriptor.read(in).requires()).extracting(ModuleDescriptor.Requires::name)
                .containsExactlyInAnyOrder("java.base", "io.vavr");
        }
    }
}
