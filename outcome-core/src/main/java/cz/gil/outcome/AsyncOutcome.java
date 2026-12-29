package cz.gil.outcome;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

import io.vavr.*;
import io.vavr.collection.List;
import io.vavr.collection.Seq;

/**
 * An asynchronous result container wrapping {@code CompletableFuture<Outcome<T>>}.
 *
 * <p>{@code AsyncOutcome<T>} is the asynchronous counterpart of {@link Outcome}. It models
 * computations that will eventually resolve to either a {@link Outcome.Success Success} or a
 * {@link Outcome.Failure Failure}, while preserving the invariant that the internal
 * {@code CompletableFuture} <em>never completes exceptionally</em> and never with null — an
 * exception from a user-supplied lambda, a failed or cancelled source future, a task rejected by
 * an executor and a null where an outcome or a future was expected are all captured as a
 * {@code Failure}.
 *
 * <h2>Explicit Executor Model</h2>
 *
 * <p>{@code AsyncOutcome} does <em>not</em> use the default {@code ForkJoinPool.commonPool()}.
 * Every operation that requires an executor takes an explicit {@link java.util.concurrent.Executor}
 * parameter. This makes thread-pool usage visible and predictable — no hidden parallelism.
 *
 * <p>If the executor rejects a task, the result is {@code Failure(Cause.of(rejection))} with the
 * {@link java.util.concurrent.RejectedExecutionException}; it is never thrown to the caller. If the
 * {@code AsyncOutcome} the operation was called on had failed already, its cause is kept:
 * {@code Failure(Cause.all(cause, Cause.of(rejection)))}.
 *
 * <p>An executor that accepts a task and then drops it (a queued task after
 * {@link java.util.concurrent.ExecutorService#shutdownNow()}) leaves the result pending forever, as
 * with {@code CompletableFuture}; bound it with {@link #timeout}.
 *
 * <h2>Functions as arguments</h2>
 *
 * <p>Operations take the {@code Checked} types nested in {@link Outcome}, so a lambda may throw a
 * checked exception. A variable of a JDK type is passed as a method reference:
 *
 * <pre>{@code
 * Executor executor = Executors.newSingleThreadExecutor();
 * Supplier<String> load = () -> "hello";
 * Function<String, Integer> size = String::length;
 * AsyncOutcome<Integer> ao = AsyncOutcome.supply(load::get, executor).map(size::apply);
 * // ao resolves to Success(5)
 * }</pre>
 *
 * <p>Only the error mapper of {@link #of(CompletableFuture, Function)} and the cause supplier of
 * {@link #filter(Outcome.CheckedPredicate, Supplier) filter} are JDK types.
 *
 * <h2>Long-lived inputs and deep recursion</h2>
 *
 * <p>An input that never completes keeps a small reference for each operation attached to it, also
 * after the result of that operation is known; a combinator keeps its other inputs with it, their
 * values included. If an {@code AsyncOutcome} that lives as long as the application, such as a
 * shutdown signal, is combined with every request, memory grows with every call. Use {@link #any}
 * there, the only one that leaves nothing behind.
 *
 * <p>A function that calls {@link #flatMapAsync} recursively on inputs that are already completed
 * runs on one stack; if it is too deep, the result is a {@code Failure} with the
 * {@link StackOverflowError}.
 *
 * <h2>Fatal errors</h2>
 *
 * <p>{@link Outcome} rethrows fatal errors ({@link OutOfMemoryError} and the like) to its caller.
 * {@code AsyncOutcome} captures them as a {@code Failure}: there is no caller to rethrow to, and a
 * future that never completes would be worse.
 *
 * <h2>Cancellation</h2>
 *
 * <p>Cancellation is not propagated to a source future. A timeout, a fail-fast combinator that
 * already has its result or a cancelled future from {@link #toCompletableFuture()} or
 * {@link #toValueFuture()} leaves the source running. In the other direction, a source that is
 * cancelled gives a {@code Failure} with the {@link java.util.concurrent.CancellationException}.
 *
 * <h2>Relationship to {@code Outcome}</h2>
 *
 * <ul>
 *   <li>{@code Outcome<T>} — synchronous, immediately available result</li>
 *   <li>{@code AsyncOutcome<T>} — asynchronous, wraps a {@code CompletableFuture<Outcome<T>>}</li>
 *   <li>Use {@link #join()} or {@link #join(java.time.Duration)} to block and unwrap to {@code Outcome<T>}</li>
 *   <li>Use {@link #toCompletableFuture()} for a lossless copy as a {@code CompletableFuture<Outcome<T>>}</li>
 *   <li>Use {@link #toCompletionStage()} for interop with APIs expecting {@code CompletionStage<T>}</li>
 *   <li>Use {@link #toValueFuture()} for callers that tell failures apart by the type of the exception</li>
 * </ul>
 *
 * <h2>API Overview</h2>
 *
 * <p>Factory methods:
 * <ul>
 *   <li>{@link #success(Object)} — wraps a value in an already-completed success</li>
 *   <li>{@link #failure(Cause)} — wraps a cause in an already-completed failure</li>
 *   <li>{@link #of(java.util.concurrent.CompletableFuture)} — wraps a raw CF, capturing exceptions</li>
 *   <li>{@link #of(java.util.concurrent.CompletableFuture, java.util.function.Function)} — wraps a raw CF with custom error mapping</li>
 *   <li>{@link #supply(Outcome.CheckedSupplier, java.util.concurrent.Executor)} — runs a supplier on an executor</li>
 *   <li>{@link #supplyOutcome(Outcome.CheckedSupplier, java.util.concurrent.Executor)} — runs a supplier returning {@code Outcome} on an executor</li>
 *   <li>{@link #supplyAsyncOutcome(Outcome.CheckedSupplier, java.util.concurrent.Executor)} — runs a supplier returning {@code AsyncOutcome} on an executor</li>
 *   <li>{@link #fromOutcome(Outcome)} — lifts an already known {@code Outcome}</li>
 *   <li>{@link #fromCompletableFuture(java.util.concurrent.CompletableFuture)} — wraps a CF that already holds an {@code Outcome}</li>
 *   <li>{@link #promise()} — completed by hand, for callback APIs</li>
 *   <li>{@link #narrow(AsyncOutcome)} — safe covariant cast helper</li>
 * </ul>
 *
 * <p>Transformations:
 * <ul>
 *   <li>{@link #map(Outcome.CheckedFunction)} — transforms the success value</li>
 *   <li>{@link #mapAsync(Outcome.CheckedFunction)} — transforms the success value via a CF-returning function</li>
 *   <li>{@link #flatMap(Outcome.CheckedFunction)} — chains with an Outcome-returning function</li>
 *   <li>{@link #flatMapAsync(Outcome.CheckedFunction)} — chains with an AsyncOutcome-returning function</li>
 *   <li>{@link #mapCause(Outcome.CheckedFunction)} — transforms the failure cause</li>
 *   <li>{@link #flatMapCause(Outcome.CheckedFunction)} — transforms the failure cause with an Outcome-returning function</li>
 *   <li>{@link #filter(Outcome.CheckedPredicate, java.util.function.Supplier)} — filters the success value by a predicate</li>
 * </ul>
 *
 * <p>Side effects:
 * <ul>
 *   <li>{@link #peek(Outcome.CheckedConsumer)} — executes an action on the success value</li>
 *   <li>{@link #peekCause(Outcome.CheckedConsumer)} — executes an action on the failure cause</li>
 *   <li>{@link #tap(Outcome.CheckedConsumer, Outcome.CheckedConsumer)} — executes the appropriate action based on state</li>
 * </ul>
 *
 * <p>Recovery:
 * <ul>
 *   <li>{@link #recover(Outcome.CheckedFunction)} — maps failure cause to a success value</li>
 *   <li>{@link #recoverAsync(Outcome.CheckedFunction)} — maps failure cause to a value via a CF-returning function</li>
 *   <li>{@link #recoverWith(Outcome.CheckedFunction)} — maps failure cause to a new Outcome</li>
 *   <li>{@link #recoverWithAsync(Outcome.CheckedFunction)} — maps failure cause to a new AsyncOutcome</li>
 *   <li>{@link #orElse(Outcome.CheckedSupplier)}, {@link #orElse(AsyncOutcome)} — provides an alternative AsyncOutcome on failure</li>
 * </ul>
 *
 * <p>Terminal / blocking:
 * <ul>
 *   <li>{@link #fold(Outcome.CheckedFunction, Outcome.CheckedFunction)} — catamorphism, maps both branches</li>
 *   <li>{@link #isDone()} — tells whether the result is known, without blocking</li>
 *   <li>{@link #join()} — blocks until completion, returns {@code Outcome<T>}</li>
 *   <li>{@link #join(java.time.Duration)} — blocks with timeout, returns {@code Outcome<T>}</li>
 * </ul>
 *
 * <p>Conversions:
 * <ul>
 *   <li>{@link #toCompletableFuture()} — lossless, returns {@code CompletableFuture<Outcome<T>>}</li>
 *   <li>{@link #toCompletionStage()} — lossy, returns {@code CompletionStage<T>} (failure → {@link CauseException})</li>
 *   <li>{@link #toValueFuture()} — lossy, returns {@code CompletableFuture<T>} (failure → the original exception)</li>
 * </ul>
 *
 * <p>Combinators:
 * <ul>
 *   <li>{@link #zip} (2–8) — fail-fast parallel combination into tuples</li>
 *   <li>{@link #sequence(Iterable)} — fail-fast parallel sequencing</li>
 *   <li>{@link #traverse(Iterable, Outcome.CheckedFunction)} — fail-fast parallel traverse</li>
 *   <li>{@link #zipAccumulating} (2–8) — error-accumulating parallel combination</li>
 *   <li>{@link #sequenceAccumulating(Iterable)} — error-accumulating parallel sequencing</li>
 *   <li>{@link #traverseAccumulating(Iterable, Outcome.CheckedFunction)} — error-accumulating parallel traverse</li>
 *   <li>{@link #firstSuccess(AsyncOutcome[])}, {@link #firstSuccess(Iterable)} — races inputs, returns first success</li>
 *   <li>{@link #any(AsyncOutcome[])} — races inputs, returns first to complete</li>
 * </ul>
 *
 * <pre>{@code
 * Executor executor = Executors.newFixedThreadPool(4);
 *
 * // Wrap a CompletableFuture
 * CompletableFuture<String> cf = CompletableFuture.supplyAsync(() -> "hello", executor);
 * AsyncOutcome<String> ao = AsyncOutcome.of(cf);
 *
 * // Chain transformations
 * AsyncOutcome<Integer> length = ao
 *     .map(String::length)
 *     .recover(cause -> 0);
 *
 * // Block for the result
 * Outcome<Integer> result = length.join();
 * // result is Success(5)
 *
 * // Parallel composition
 * AsyncOutcome<Tuple2<String, Integer>> both = AsyncOutcome.zip(
 *     AsyncOutcome.success("hello"),
 *     AsyncOutcome.success(42));
 * // both resolves to Success(Tuple2("hello", 42))
 * }</pre>
 *
 * @param <T> the type of the success value
 * @see Outcome
 * @see Cause
 * @see CauseException
 */
public final class AsyncOutcome<T> {

    /**
     * Never completes exceptionally and never with null. Must not leave this class: a caller could
     * cancel or complete it.
     */
    private final CompletableFuture<Outcome<T>> future;

    /** More nested wrappers than this are taken for a cycle. */
    private static final int MAX_WRAPPERS = 1000;

    private AsyncOutcome(CompletableFuture<Outcome<T>> future) {
        this.future = future;
    }

    // --- Factory methods ---

    /**
     * Returns an already-completed {@code AsyncOutcome} containing {@code Success(value)}.
     *
     * <p>The returned instance is immediately resolved — no asynchronous computation is involved.
     * This is useful for lifting a known value into the {@code AsyncOutcome} type so it can
     * participate in combinators like {@link #zip} or be returned from {@link #flatMapAsync}.
     *
     * @param value the success value (null is accepted, following Vavr convention)
     * @param <T> the type of the success value
     * @return an already-completed {@code AsyncOutcome} containing {@code Success(value)}
     *
     * <pre>{@code
     * // Success path
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * Outcome<String> result = ao.join();
     * // result is Success("hello")
     *
     * // Null is a valid success value
     * AsyncOutcome<String> nullAo = AsyncOutcome.success(null);
     * // nullAo resolves to Success(null)
     * }</pre>
     */
    public static <T> AsyncOutcome<T> success(T value) {
        return new AsyncOutcome<>(CompletableFuture.completedFuture(Outcome.success(value)));
    }

    /**
     * Returns an already-completed {@code AsyncOutcome} containing {@code Failure(cause)}.
     *
     * <p>The returned instance is immediately resolved — no asynchronous computation is involved.
     * This is useful for lifting a known error into the {@code AsyncOutcome} type so it can
     * participate in combinators or be returned from recovery/flatMap operations.
     *
     * @param cause the failure cause (must not be null)
     * @param <T> the type of the success value
     * @return an already-completed {@code AsyncOutcome} containing {@code Failure(cause)}
     * @throws NullPointerException if {@code cause} is null
     *
     * <pre>{@code
     * // Failure path
     * AsyncOutcome<String> ao = AsyncOutcome.failure(Cause.of("not found"));
     * Outcome<String> result = ao.join();
     * // result is Failure(Cause("not found"))
     *
     * // Use in recovery chains
     * AsyncOutcome<String> recovered = ao.recover(c -> "default");
     * // recovered resolves to Success("default")
     * }</pre>
     */
    public static <T> AsyncOutcome<T> failure(Cause cause) {
        Objects.requireNonNull(cause, "cause must not be null");
        return new AsyncOutcome<>(CompletableFuture.completedFuture(Outcome.failure(cause)));
    }

    /**
     * Wraps a {@code CompletableFuture<T>} into an {@code AsyncOutcome<T>}.
     *
     * <p>Normal completion maps to {@code Success(value)}; exceptional completion maps to
     * {@code Failure(Cause.of(throwable))}. The resulting internal CF never completes
     * exceptionally.
     *
     * <p>{@code CompletionException} and {@code ExecutionException} wrappers are removed first, so
     * the cause holds the original exception; a {@link CauseException} gives back the {@link Cause}
     * it carries. A cancelled {@code cf} gives a {@code Failure} whose {@link Cause#exception()} is
     * the {@code CancellationException}.
     *
     * <p>Cancellation does not travel the other way: nothing done to the returned
     * {@code AsyncOutcome}, a {@link #timeout} included, cancels {@code cf}. Keep a reference to
     * {@code cf} if you need to cancel it.
     *
     * @param cf the {@code CompletableFuture} to wrap (must not be null)
     * @param <T> the type of the success value
     * @return an {@code AsyncOutcome} that resolves when {@code cf} completes
     * @throws NullPointerException if {@code cf} is null
     *
     * <pre>{@code
     * // Success path — normal CF completion
     * CompletableFuture<String> cf = CompletableFuture.completedFuture("hello");
     * AsyncOutcome<String> ao = AsyncOutcome.of(cf);
     * // ao resolves to Success("hello")
     *
     * // Failure path — exceptional CF completion
     * CompletableFuture<String> failed = CompletableFuture.failedFuture(
     *     new RuntimeException("boom"));
     * AsyncOutcome<String> failedAo = AsyncOutcome.of(failed);
     * // failedAo resolves to Failure(Cause.of(RuntimeException("boom")))
     * }</pre>
     */
    public static <T> AsyncOutcome<T> of(CompletableFuture<? extends T> cf) {
        Objects.requireNonNull(cf, "cf must not be null");
        return handled(cf, (value, throwable) ->
            throwable != null ? captured(unwrap(throwable)) : Outcome.success(value));
    }

    /**
     * Wraps a {@code CompletableFuture<T>} with a custom error mapper.
     *
     * <p>Normal completion maps to {@code Success(value)}; exceptional completion is passed to
     * {@code errorMapper} to produce a custom {@link Cause}. The mapper receives the original
     * exception, without {@code CompletionException} and {@code ExecutionException} wrappers; for a
     * cancelled {@code cf} it is the {@code CancellationException}. If the error mapper itself
     * throws or returns null, that is captured as a {@code Failure}. The resulting internal
     * CF never completes exceptionally, and {@code cf} is never cancelled from here.
     *
     * @param cf the {@code CompletableFuture} to wrap (must not be null)
     * @param errorMapper function to convert a throwable into a custom {@link Cause} (must not be null)
     * @param <T> the type of the success value
     * @return an {@code AsyncOutcome} that resolves when {@code cf} completes
     * @throws NullPointerException if {@code cf} or {@code errorMapper} is null
     *
     * <pre>{@code
     * // Success path — errorMapper not invoked
     * CompletableFuture<String> cf = CompletableFuture.completedFuture("hello");
     * AsyncOutcome<String> ao = AsyncOutcome.of(cf, t -> Cause.of("custom: " + t.getMessage()));
     * // ao resolves to Success("hello")
     *
     * // Failure path — custom error mapping
     * CompletableFuture<String> failed = CompletableFuture.failedFuture(
     *     new RuntimeException("boom"));
     * AsyncOutcome<String> failedAo = AsyncOutcome.of(failed,
     *     t -> Cause.of("HTTP error: " + t.getMessage()));
     * // failedAo resolves to Failure(Cause("HTTP error: boom"))
     * }</pre>
     */
    public static <T> AsyncOutcome<T> of(
            CompletableFuture<? extends T> cf, Function<? super Throwable, ? extends Cause> errorMapper) {
        Objects.requireNonNull(cf, "cf must not be null");
        Objects.requireNonNull(errorMapper, "errorMapper must not be null");
        return handled(cf, (value, throwable) ->
            throwable == null ? Outcome.success(value) : capture(() -> Outcome.failure(Objects.requireNonNull(
                errorMapper.apply(unwrap(throwable)), "errorMapper returned null Cause"))));
    }

    /**
     * Lifts an {@code Outcome} into an already-completed {@code AsyncOutcome}.
     *
     * <p>The same as {@link Outcome#toAsync()}, usable as a method reference or where the
     * {@code Outcome} is an argument.
     *
     * @param outcome the outcome to lift (must not be null)
     * @param <T> the type of the success value
     * @return an already-completed {@code AsyncOutcome} containing {@code outcome}
     * @throws NullPointerException if {@code outcome} is null
     *
     * <pre>{@code
     * AsyncOutcome<Integer> ao = AsyncOutcome.fromOutcome(Outcome.of(() -> Integer.parseInt("42")));
     * // ao resolves to Success(42)
     *
     * AsyncOutcome<Integer> failed = AsyncOutcome.fromOutcome(Outcome.failure(Cause.of("error")));
     * // failed resolves to Failure(Cause("error"))
     * }</pre>
     */
    public static <T> AsyncOutcome<T> fromOutcome(Outcome<? extends T> outcome) {
        Objects.requireNonNull(outcome, "outcome must not be null");
        return new AsyncOutcome<>(CompletableFuture.completedFuture(Outcome.narrow(outcome)));
    }

    /**
     * Wraps a {@code CompletableFuture} that already holds an {@code Outcome}, without nesting it.
     *
     * <p>The inverse of {@link #toCompletableFuture()}. The {@code Outcome} is taken as it is. An
     * exceptional completion, a cancellation and a null {@code Outcome} are a {@code Failure}, as
     * in {@link #of(CompletableFuture)}. Nothing done to the returned {@code AsyncOutcome} cancels
     * {@code cf}.
     *
     * @param cf the future to wrap (must not be null)
     * @param <T> the type of the success value
     * @return an {@code AsyncOutcome} that resolves when {@code cf} completes
     * @throws NullPointerException if {@code cf} is null
     *
     * <pre>{@code
     * CompletableFuture<Outcome<String>> cf = AsyncOutcome.success("hello").toCompletableFuture();
     * AsyncOutcome<String> ao = AsyncOutcome.fromCompletableFuture(cf);
     * // ao resolves to Success("hello")
     *
     * AsyncOutcome<String> failed = AsyncOutcome.fromCompletableFuture(
     *     CompletableFuture.failedFuture(new RuntimeException("boom")));
     * // failed resolves to Failure(Cause.of(RuntimeException("boom")))
     * }</pre>
     */
    public static <T> AsyncOutcome<T> fromCompletableFuture(CompletableFuture<? extends Outcome<? extends T>> cf) {
        Objects.requireNonNull(cf, "cf must not be null");
        return handled(cf, (outcome, throwable) -> {
            if (throwable != null) {
                return captured(unwrap(throwable));
            }
            return outcome != null ? Outcome.narrow(outcome)
                : captured(new NullPointerException("future completed with null Outcome"));
        });
    }

    /**
     * Narrows a widened {@code AsyncOutcome<? extends T>} to {@code AsyncOutcome<T>}.
     *
     * <p>This is a safe covariant cast helper, the counterpart of {@link Outcome#narrow(Outcome)}:
     * an {@code AsyncOutcome} only ever produces values.
     *
     * @param asyncOutcome the {@code AsyncOutcome} to narrow (must not be null)
     * @param <T> the target type
     * @return the same instance with a narrowed type
     * @throws NullPointerException if {@code asyncOutcome} is null
     *
     * <pre>{@code
     * AsyncOutcome<Integer> ints = AsyncOutcome.success(42);
     * AsyncOutcome<Number> numbers = AsyncOutcome.narrow(ints);
     * // numbers is the same instance as ints
     * }</pre>
     */
    @SuppressWarnings("unchecked")
    public static <T> AsyncOutcome<T> narrow(AsyncOutcome<? extends T> asyncOutcome) {
        Objects.requireNonNull(asyncOutcome, "asyncOutcome must not be null");
        return (AsyncOutcome<T>) asyncOutcome;
    }

    /**
     * Runs {@code supplier} on the given {@code executor}, wrapping the result.
     *
     * <p>The supplier is executed asynchronously on the provided executor. A normal return value
     * is wrapped as {@code Success(value)}; any thrown {@code Throwable}, a checked exception
     * included, is captured as {@code Failure(Cause.of(throwable))}. Unlike
     * {@code CompletableFuture.supplyAsync()}, the executor is always explicit — no hidden
     * {@code ForkJoinPool} usage.
     *
     * <p>If the executor rejects the task, nothing is thrown here: the result is
     * {@code Failure(Cause.of(rejection))}.
     *
     * @param supplier the supplier to execute (must not be null)
     * @param executor the executor to run the supplier on (must not be null);
     *        a rejected task gives {@code Failure(Cause.of(rejection))}
     * @param <T> the type of the success value
     * @return an {@code AsyncOutcome} that resolves when the supplier completes
     * @throws NullPointerException if {@code supplier} or {@code executor} is null
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     *
     * // Success path
     * AsyncOutcome<String> ao = AsyncOutcome.supply(() -> "computed", executor);
     * // ao resolves to Success("computed")
     *
     * // Failure path — exception captured automatically
     * AsyncOutcome<String> failed = AsyncOutcome.supply(() -> {
     *     throw new RuntimeException("boom");
     * }, executor);
     * // failed resolves to Failure(Cause.of(RuntimeException("boom")))
     *
     * // A blocking call that throws a checked exception needs no try/catch
     * AsyncOutcome<String> text = AsyncOutcome.supply(() -> Files.readString(Path.of("missing.txt")), executor);
     * // text resolves to Failure(Cause.of(NoSuchFileException)) if there is no such file
     * }</pre>
     */
    public static <T> AsyncOutcome<T> supply(Outcome.CheckedSupplier<? extends T> supplier, Executor executor) {
        Objects.requireNonNull(supplier, "supplier must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        return start(() -> Outcome.success(supplier.getChecked()), executor);
    }

    /**
     * Runs a supplier returning {@code Outcome<T>} on the given {@code executor}.
     *
     * <p>The supplier is executed asynchronously on the provided executor. The returned
     * {@code Outcome} is preserved unchanged — if the supplier returns a {@code Failure},
     * it remains a {@code Failure}. Any thrown {@code Throwable}, a checked exception included, is
     * captured as {@code Failure(Cause.of(throwable))}. A null {@code Outcome} is a {@code Failure} with a
     * {@code NullPointerException}. If the executor rejects the task, nothing is thrown here: the
     * result is {@code Failure(Cause.of(rejection))}.
     *
     * <p>This is useful when a blocking call already returns {@code Outcome<T>} and you want
     * to run it asynchronously without double-wrapping.
     *
     * @param supplier the supplier returning an {@code Outcome} (must not be null)
     * @param executor the executor to run the supplier on (must not be null);
     *        a rejected task gives {@code Failure(Cause.of(rejection))}
     * @param <T> the type of the success value
     * @return an {@code AsyncOutcome} that resolves when the supplier completes
     * @throws NullPointerException if {@code supplier} or {@code executor} is null
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     *
     * // Success path — supplier returns Success
     * AsyncOutcome<String> ao = AsyncOutcome.supplyOutcome(
     *     () -> Outcome.success("hello"), executor);
     * // ao resolves to Success("hello")
     *
     * // Failure path — supplier returns Failure (preserved as-is)
     * AsyncOutcome<String> failed = AsyncOutcome.supplyOutcome(
     *     () -> Outcome.failure(Cause.of("not found")), executor);
     * // failed resolves to Failure(Cause("not found"))
     *
     * // Exception path — supplier throws
     * AsyncOutcome<String> threw = AsyncOutcome.supplyOutcome(() -> {
     *     throw new RuntimeException("boom");
     * }, executor);
     * // threw resolves to Failure(Cause.of(RuntimeException("boom")))
     * }</pre>
     */
    public static <T> AsyncOutcome<T> supplyOutcome(
            Outcome.CheckedSupplier<? extends Outcome<? extends T>> supplier, Executor executor) {
        Objects.requireNonNull(supplier, "supplier must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        return start(() -> Outcome.narrow(
            Objects.requireNonNull(supplier.getChecked(), "supplier returned null Outcome")), executor);
    }

    /**
     * Runs a supplier that returns an {@code AsyncOutcome<T>} on the given executor, without
     * nesting the result.
     *
     * <p>Only the call of the supplier runs on the executor; its thread is not held until the
     * returned {@code AsyncOutcome} completes. Any thrown {@code Throwable}, a checked exception
     * included, is captured as {@code Failure(Cause.of(throwable))}. A null {@code AsyncOutcome} is a
     * {@code Failure} with a {@code NullPointerException}. If the executor rejects the task,
     * nothing is thrown here: the result is {@code Failure(Cause.of(rejection))}.
     *
     * <p>If the source of the returned {@code AsyncOutcome} is cancelled, the result is a
     * {@code Failure}. If the returned one never completes, the result stays pending; use
     * {@link #timeout} to bound it.
     *
     * <p>This is useful when starting an asynchronous call may itself block or take long. A supplier
     * of a plain value belongs to {@link #supply}, the counterpart of
     * {@code CompletableFuture.supplyAsync}.
     *
     * @param supplier the supplier returning an {@code AsyncOutcome} (must not be null)
     * @param executor the executor to run the supplier on (must not be null);
     *        a rejected task gives {@code Failure(Cause.of(rejection))}
     * @param <T> the type of the success value
     * @return an {@code AsyncOutcome} that resolves when the returned one completes
     * @throws NullPointerException if {@code supplier} or {@code executor} is null
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     *
     * AsyncOutcome<String> ao = AsyncOutcome.supplyAsyncOutcome(
     *     () -> AsyncOutcome.success("hello"), executor);
     * // ao resolves to Success("hello")
     *
     * // Exception path — supplier throws
     * AsyncOutcome<String> threw = AsyncOutcome.supplyAsyncOutcome(() -> {
     *     throw new RuntimeException("boom");
     * }, executor);
     * // threw resolves to Failure(Cause.of(RuntimeException("boom")))
     * }</pre>
     */
    public static <T> AsyncOutcome<T> supplyAsyncOutcome(
            Outcome.CheckedSupplier<? extends AsyncOutcome<? extends T>> supplier, Executor executor) {
        Objects.requireNonNull(supplier, "supplier must not be null");
        return AsyncOutcome.<Void>success(null).flatMapAsync(ignored ->
            Objects.requireNonNull(supplier.getChecked(), "supplier returned null AsyncOutcome"), executor);
    }

    /**
     * Creates a {@link Promise}: an {@code AsyncOutcome} that you complete by hand.
     *
     * <p>Meant for callback APIs. Give {@link Promise#outcome()} to the consumer and keep the
     * promise for the producer. An outcome whose promise is never completed stays pending; use
     * {@link #timeout} to bound it.
     *
     * @param <T> the type of the success value
     * @return a new, not yet completed promise
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     * AsyncOutcome.Promise<String> promise = AsyncOutcome.promise();
     * executor.execute(() -> promise.succeed("hello"));
     *
     * AsyncOutcome<Integer> length = promise.outcome().map(String::length);
     * // length resolves to Success(5)
     * }</pre>
     */
    public static <T> Promise<T> promise() {
        return new Promise<>();
    }

    // --- Core operations ---

    /**
     * Applies {@code mapper} to the value if this is a {@code Success}, returning a new
     * {@code AsyncOutcome<U>}.
     *
     * <p>Short-circuits on {@code Failure} — the mapper is not invoked and the original cause
     * is propagated. Exceptions thrown by the mapper are captured as
     * {@code Failure(Cause.of(throwable))}.
     *
     * @param mapper the function to apply to the success value (must not be null)
     * @param <U> the type of the mapped value
     * @return a new {@code AsyncOutcome<U>} with the mapped value, or the original failure
     * @throws NullPointerException if {@code mapper} is null
     *
     * <pre>{@code
     * // Success path
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<Integer> mapped = ao.map(String::length);
     * // mapped resolves to Success(5)
     *
     * // Failure path — mapper not invoked
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("error"));
     * AsyncOutcome<Integer> result = failed.map(String::length);
     * // result resolves to Failure(Cause("error"))
     *
     * // Exception in mapper — captured as Failure
     * AsyncOutcome<String> ao2 = AsyncOutcome.success("hello");
     * AsyncOutcome<Integer> threw = ao2.map(s -> { throw new RuntimeException("boom"); });
     * // threw resolves to Failure(Cause.of(RuntimeException("boom")))
     * }</pre>
     */
    public <U> AsyncOutcome<U> map(Outcome.CheckedFunction<? super T, ? extends U> mapper) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        return then(outcome -> outcome.map(mapper));
    }

    /**
     * Applies {@code mapper} to the value on the given {@code executor} if this is a {@code Success}.
     *
     * <p>The mapper runs on the specified executor, not the thread that completed the previous
     * stage. Short-circuits on {@code Failure}. Exceptions captured as
     * {@code Failure(Cause.of(throwable))}.
     *
     * @param mapper the function to apply to the success value (must not be null)
     * @param executor the executor to run the mapper on (must not be null);
     *        a rejected task gives {@code Failure(Cause.of(rejection))}
     * @param <U> the type of the mapped value
     * @return a new {@code AsyncOutcome<U>} with the mapped value, or the original failure
     * @throws NullPointerException if {@code mapper} or {@code executor} is null
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     *
     * // Success path — mapper runs on the specified executor
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<Integer> mapped = ao.map(String::length, executor);
     * // mapped resolves to Success(5)
     *
     * // Failure path — mapper not invoked
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("error"));
     * AsyncOutcome<Integer> result = failed.map(String::length, executor);
     * // result resolves to Failure(Cause("error"))
     * }</pre>
     */
    public <U> AsyncOutcome<U> map(Outcome.CheckedFunction<? super T, ? extends U> mapper, Executor executor) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        return then(outcome -> outcome.map(mapper), executor);
    }

    /**
     * Applies {@code mapper} (returning a raw {@code CompletableFuture<U>}) to the value if this
     * is a {@code Success}, wrapping the result to preserve the CF invariant.
     *
     * <p>Short-circuits on {@code Failure}. The raw CF returned by the mapper is wrapped via
     * {@link AsyncOutcome#of(CompletableFuture)} — exceptional completion of the CF is captured
     * as {@code Failure(Cause.of(throwable))}.
     *
     * <p>Use this when the transformation returns a {@code CompletableFuture<U>}. If the
     * transformation returns an {@code AsyncOutcome<U>}, use {@link #flatMapAsync} instead.
     *
     * @param mapper the function returning a {@code CompletableFuture<U>} (must not be null)
     * @param <U> the type of the mapped value
     * @return a new {@code AsyncOutcome<U>} with the mapped value, or the original failure
     * @throws NullPointerException if {@code mapper} is null
     *
     * <pre>{@code
     * // Success path — mapper returns a CompletableFuture
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<Integer> mapped = ao.mapAsync(
     *     s -> CompletableFuture.completedFuture(s.length()));
     * // mapped resolves to Success(5)
     *
     * // Failure path — mapper not invoked
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("error"));
     * AsyncOutcome<Integer> result = failed.mapAsync(
     *     s -> CompletableFuture.completedFuture(s.length()));
     * // result resolves to Failure(Cause("error"))
     *
     * // CF from mapper completes exceptionally — captured as Failure
     * AsyncOutcome<String> ao2 = AsyncOutcome.success("hello");
     * AsyncOutcome<Integer> threw = ao2.mapAsync(
     *     s -> CompletableFuture.failedFuture(new RuntimeException("boom")));
     * // threw resolves to Failure(Cause.of(RuntimeException("boom")))
     * }</pre>
     */
    public <U> AsyncOutcome<U> mapAsync(Outcome.CheckedFunction<? super T, ? extends CompletableFuture<? extends U>> mapper) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        return thenAsync(outcome -> onSuccess(outcome, value ->
            AsyncOutcome.<U>of(Objects.requireNonNull(mapper.applyChecked(value), "mapper returned null CompletableFuture")).future));
    }

    /**
     * Applies {@code mapper} (returning a raw {@code CompletableFuture<U>}) on the given
     * {@code executor} if this is a {@code Success}.
     *
     * <p>The mapper is invoked on the specified executor. Short-circuits on {@code Failure}.
     * The raw CF returned by the mapper is wrapped via {@link AsyncOutcome#of(CompletableFuture)}:
     * its exceptional completion is captured as {@code Failure(Cause.of(throwable))}.
     *
     * @param mapper the function returning a {@code CompletableFuture<U>} (must not be null)
     * @param executor the executor to run the mapper on (must not be null);
     *        a rejected task gives {@code Failure(Cause.of(rejection))}
     * @param <U> the type of the mapped value
     * @return a new {@code AsyncOutcome<U>} with the mapped value, or the original failure
     * @throws NullPointerException if {@code mapper} or {@code executor} is null
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     *
     * // Success path
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<Integer> mapped = ao.mapAsync(
     *     s -> CompletableFuture.completedFuture(s.length()), executor);
     * // mapped resolves to Success(5)
     *
     * // Failure path — mapper not invoked
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("error"));
     * AsyncOutcome<Integer> result = failed.mapAsync(
     *     s -> CompletableFuture.completedFuture(s.length()), executor);
     * // result resolves to Failure(Cause("error"))
     * }</pre>
     */
    public <U> AsyncOutcome<U> mapAsync(Outcome.CheckedFunction<? super T, ? extends CompletableFuture<? extends U>> mapper, Executor executor) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        return thenAsync(outcome -> onSuccess(outcome, value ->
            AsyncOutcome.<U>of(Objects.requireNonNull(mapper.applyChecked(value), "mapper returned null CompletableFuture")).future), executor);
    }

    /**
     * Applies {@code mapper} (returning {@code Outcome<U>}) to the value if this is a
     * {@code Success}, flattening the result.
     *
     * <p>Short-circuits on {@code Failure} — the mapper is not invoked. Delegates to
     * {@link Outcome#flatMap}. Exceptions captured as {@code Failure(Cause.of(throwable))}.
     *
     * <p>Use this when the mapper returns a synchronous {@code Outcome<U>}. If the mapper
     * returns an {@code AsyncOutcome<U>}, use {@link #flatMapAsync} instead.
     *
     * @param mapper the function returning an {@code Outcome<U>} (must not be null)
     * @param <U> the type of the mapped value
     * @return a new {@code AsyncOutcome<U>} with the flattened result, or the original failure
     * @throws NullPointerException if {@code mapper} is null
     *
     * <pre>{@code
     * // Success path — chaining with Outcome-returning function
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<Integer> chained = ao.flatMap(s -> Outcome.success(s.length()));
     * // chained resolves to Success(5)
     *
     * // Failure path — mapper not invoked
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("error"));
     * AsyncOutcome<Integer> result = failed.flatMap(s -> Outcome.success(s.length()));
     * // result resolves to Failure(Cause("error"))
     *
     * // Mapper returns Failure — propagated
     * AsyncOutcome<String> ao2 = AsyncOutcome.success("hello");
     * AsyncOutcome<Integer> mapped = ao2.flatMap(s -> Outcome.failure(Cause.of("validation failed")));
     * // mapped resolves to Failure(Cause("validation failed"))
     * }</pre>
     */
    public <U> AsyncOutcome<U> flatMap(Outcome.CheckedFunction<? super T, ? extends Outcome<? extends U>> mapper) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        return then(outcome -> outcome.flatMap(mapper));
    }

    /**
     * Applies {@code mapper} (returning {@code Outcome<U>}) on the given {@code executor} if this
     * is a {@code Success}, flattening the result.
     *
     * <p>The mapper is invoked on the specified executor. Short-circuits on {@code Failure}.
     * Exceptions captured as {@code Failure(Cause.of(throwable))}.
     *
     * @param mapper the function returning an {@code Outcome<U>} (must not be null)
     * @param executor the executor to run the mapper on (must not be null);
     *        a rejected task gives {@code Failure(Cause.of(rejection))}
     * @param <U> the type of the mapped value
     * @return a new {@code AsyncOutcome<U>} with the flattened result, or the original failure
     * @throws NullPointerException if {@code mapper} or {@code executor} is null
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     *
     * // Success path
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<Integer> chained = ao.flatMap(
     *     s -> Outcome.success(s.length()), executor);
     * // chained resolves to Success(5)
     *
     * // Failure path — mapper not invoked
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("error"));
     * AsyncOutcome<Integer> result = failed.flatMap(
     *     s -> Outcome.success(s.length()), executor);
     * // result resolves to Failure(Cause("error"))
     * }</pre>
     */
    public <U> AsyncOutcome<U> flatMap(Outcome.CheckedFunction<? super T, ? extends Outcome<? extends U>> mapper, Executor executor) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        return then(outcome -> outcome.flatMap(mapper), executor);
    }

    /**
     * Applies {@code mapper} (returning {@code AsyncOutcome<U>}) to the value if this is a
     * {@code Success}, flattening the result.
     *
     * <p>Short-circuits on {@code Failure}. This is the primary chaining operation when the
     * transformation itself is asynchronous. Exceptions captured as
     * {@code Failure(Cause.of(throwable))}.
     *
     * <p>Use this when the mapper returns an {@code AsyncOutcome<U>}. If the mapper returns a
     * synchronous {@code Outcome<U>}, use {@link #flatMap} instead. If it returns a raw
     * {@code CompletableFuture<U>}, use {@link #mapAsync}.
     *
     * @param mapper the function returning an {@code AsyncOutcome<U>} (must not be null)
     * @param <U> the type of the mapped value
     * @return a new {@code AsyncOutcome<U>} with the flattened result, or the original failure
     * @throws NullPointerException if {@code mapper} is null
     *
     * <pre>{@code
     * // Success path — chaining async operations
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<Integer> chained = ao.flatMapAsync(
     *     s -> AsyncOutcome.success(s.length()));
     * // chained resolves to Success(5)
     *
     * // Failure path — mapper not invoked
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("error"));
     * AsyncOutcome<Integer> result = failed.flatMapAsync(
     *     s -> AsyncOutcome.success(s.length()));
     * // result resolves to Failure(Cause("error"))
     *
     * // Mapper returns Failure — propagated
     * AsyncOutcome<String> ao2 = AsyncOutcome.success("hello");
     * AsyncOutcome<Integer> mapped = ao2.flatMapAsync(
     *     s -> AsyncOutcome.failure(Cause.of("async validation failed")));
     * // mapped resolves to Failure(Cause("async validation failed"))
     * }</pre>
     */
    public <U> AsyncOutcome<U> flatMapAsync(Outcome.CheckedFunction<? super T, ? extends AsyncOutcome<? extends U>> mapper) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        return thenAsync(outcome -> onSuccess(outcome, value ->
            inner(mapper.applyChecked(value), "mapper returned null AsyncOutcome")));
    }

    /**
     * Applies {@code mapper} (returning {@code AsyncOutcome<U>}) on the given {@code executor} if
     * this is a {@code Success}, flattening the result.
     *
     * <p>The mapper is invoked on the specified executor. Short-circuits on {@code Failure}.
     * Exceptions captured as {@code Failure(Cause.of(throwable))}.
     *
     * @param mapper the function returning an {@code AsyncOutcome<U>} (must not be null)
     * @param executor the executor to run the mapper on (must not be null);
     *        a rejected task gives {@code Failure(Cause.of(rejection))}
     * @param <U> the type of the mapped value
     * @return a new {@code AsyncOutcome<U>} with the flattened result, or the original failure
     * @throws NullPointerException if {@code mapper} or {@code executor} is null
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     *
     * // Success path
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<Integer> chained = ao.flatMapAsync(
     *     s -> AsyncOutcome.success(s.length()), executor);
     * // chained resolves to Success(5)
     *
     * // Failure path — mapper not invoked
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("error"));
     * AsyncOutcome<Integer> result = failed.flatMapAsync(
     *     s -> AsyncOutcome.success(s.length()), executor);
     * // result resolves to Failure(Cause("error"))
     * }</pre>
     */
    public <U> AsyncOutcome<U> flatMapAsync(Outcome.CheckedFunction<? super T, ? extends AsyncOutcome<? extends U>> mapper, Executor executor) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        return thenAsync(outcome -> onSuccess(outcome, value ->
            inner(mapper.applyChecked(value), "mapper returned null AsyncOutcome")), executor);
    }

    /**
     * Applies {@code mapper} to the cause if this is a {@code Failure}.
     *
     * <p>Short-circuits on {@code Success} — the mapper is not invoked. If the mapper throws or
     * returns null, the new exception replaces the original cause, as in
     * {@link Outcome#mapCause(Outcome.CheckedFunction)}.
     *
     * @param mapper the function to apply to the failure cause (must not be null)
     * @return a new {@code AsyncOutcome<T>} with the mapped cause, or the original success
     * @throws NullPointerException if {@code mapper} is null
     *
     * <pre>{@code
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("not found"));
     * AsyncOutcome<String> mapped = failed.mapCause(
     *     cause -> Cause.of("user: " + cause.message()));
     * // mapped resolves to Failure(Cause("user: not found"))
     * }</pre>
     */
    public AsyncOutcome<T> mapCause(Outcome.CheckedFunction<? super Cause, ? extends Cause> mapper) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        return then(outcome -> outcome.mapCause(mapper));
    }

    /**
     * Applies {@code mapper} to the cause on the given {@code executor} if this is a
     * {@code Failure}.
     *
     * <p>Like {@link #mapCause(Outcome.CheckedFunction)}, but the function runs on the specified
     * executor, not on the thread that completed the previous stage.
     *
     * @param mapper the function to apply to the failure cause (must not be null)
     * @param executor the executor to run the function on (must not be null);
     *        a rejected task gives {@code Failure(Cause.of(rejection))}
     * @return a new {@code AsyncOutcome<T>} with the mapped cause, or the original success
     * @throws NullPointerException if any argument is null
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     *
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("not found"));
     * AsyncOutcome<String> mapped = failed.mapCause(
     *     cause -> Cause.of("user: " + cause.message()), executor);
     * // mapped resolves to Failure(Cause("user: not found"))
     * }</pre>
     */
    public AsyncOutcome<T> mapCause(Outcome.CheckedFunction<? super Cause, ? extends Cause> mapper, Executor executor) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        return then(outcome -> outcome.mapCause(mapper), executor);
    }

    /**
     * Applies {@code mapper} (returning {@code Outcome<T>}) to the cause if this is a
     * {@code Failure}, flattening the result.
     *
     * <p>Short-circuits on {@code Success} — the mapper is not invoked. The mapper may return a
     * {@code Failure} with another cause or a {@code Success}. If it throws or returns null, the
     * new exception replaces the original cause, as in
     * {@link Outcome#flatMapCause(Outcome.CheckedFunction)}.
     *
     * @param mapper the function returning an {@code Outcome<T>} (must not be null)
     * @return a new {@code AsyncOutcome<T>} with the mapper's result, or the original success
     * @throws NullPointerException if {@code mapper} is null
     *
     * <pre>{@code
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("not found"));
     * AsyncOutcome<String> mapped = failed.flatMapCause(
     *     cause -> Outcome.failure(Cause.of("user: " + cause.message())));
     * // mapped resolves to Failure(Cause("user: not found"))
     * }</pre>
     */
    public AsyncOutcome<T> flatMapCause(Outcome.CheckedFunction<? super Cause, ? extends Outcome<? extends T>> mapper) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        return then(outcome -> outcome.flatMapCause(mapper));
    }

    /**
     * Applies {@code mapper} (returning {@code Outcome<T>}) to the cause on the given
     * {@code executor} if this is a {@code Failure}, flattening the result.
     *
     * <p>Like {@link #flatMapCause(Outcome.CheckedFunction)}, but the function runs on the specified
     * executor, not on the thread that completed the previous stage.
     *
     * @param mapper the function returning an {@code Outcome<T>} (must not be null)
     * @param executor the executor to run the function on (must not be null);
     *        a rejected task gives {@code Failure(Cause.of(rejection))}
     * @return a new {@code AsyncOutcome<T>} with the mapper's result, or the original success
     * @throws NullPointerException if any argument is null
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     *
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("not found"));
     * AsyncOutcome<String> mapped = failed.flatMapCause(
     *     cause -> Outcome.failure(Cause.of("user: " + cause.message())), executor);
     * // mapped resolves to Failure(Cause("user: not found"))
     * }</pre>
     */
    public AsyncOutcome<T> flatMapCause(Outcome.CheckedFunction<? super Cause, ? extends Outcome<? extends T>> mapper, Executor executor) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        return then(outcome -> outcome.flatMapCause(mapper), executor);
    }

    /**
     * Keeps the success value if it matches {@code predicate}, otherwise fails with the cause from
     * {@code causeSupplier}.
     *
     * <p>Short-circuits on {@code Failure} — the predicate is not invoked. If the predicate or the
     * supplier throws, or the supplier returns null, the result is a {@code Failure} with that
     * exception.
     *
     * @param predicate the predicate to test the success value (must not be null)
     * @param causeSupplier supplies the cause if the predicate returns {@code false} (must not be null)
     * @return a new {@code AsyncOutcome<T>} with the original result, or the failure of a rejected value
     * @throws NullPointerException if {@code predicate} or {@code causeSupplier} is null
     *
     * <pre>{@code
     * AsyncOutcome<Integer> ao = AsyncOutcome.success(42);
     * AsyncOutcome<Integer> rejected = ao.filter(
     *     n -> n > 100, () -> Cause.of("too small"));
     * // rejected resolves to Failure(Cause("too small"))
     * }</pre>
     */
    public AsyncOutcome<T> filter(Outcome.CheckedPredicate<? super T> predicate, Supplier<? extends Cause> causeSupplier) {
        Objects.requireNonNull(predicate, "predicate must not be null");
        Objects.requireNonNull(causeSupplier, "causeSupplier must not be null");
        return then(outcome -> outcome.filter(predicate, causeSupplier));
    }

    /**
     * Tests the success value on the given {@code executor}, otherwise fails with the cause from
     * {@code causeSupplier}.
     *
     * <p>Like {@link #filter(Outcome.CheckedPredicate, java.util.function.Supplier)}, but the function runs on the specified
     * executor, not on the thread that completed the previous stage.
     *
     * @param predicate the predicate to test the success value (must not be null)
     * @param causeSupplier supplies the cause if the predicate returns {@code false} (must not be null)
     * @param executor the executor to run the function on (must not be null);
     *        a rejected task gives {@code Failure(Cause.of(rejection))}
     * @return a new {@code AsyncOutcome<T>} with the original result, or the failure of a rejected value
     * @throws NullPointerException if any argument is null
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     *
     * AsyncOutcome<Integer> ao = AsyncOutcome.success(42);
     * AsyncOutcome<Integer> rejected = ao.filter(
     *     n -> n > 100, () -> Cause.of("too small"), executor);
     * // rejected resolves to Failure(Cause("too small"))
     * }</pre>
     */
    public AsyncOutcome<T> filter(Outcome.CheckedPredicate<? super T> predicate, Supplier<? extends Cause> causeSupplier, Executor executor) {
        Objects.requireNonNull(predicate, "predicate must not be null");
        Objects.requireNonNull(causeSupplier, "causeSupplier must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        return then(outcome -> outcome.filter(predicate, causeSupplier), executor);
    }

    /**
     * Returns a new {@code AsyncOutcome<T>} that resolves to {@code Failure(timeoutCause)} if the
     * underlying computation does not complete within {@code duration}.
     *
     * <p>The original computation is <em>not</em> cancelled — only the returned copy
     * times out. If the computation completes before the deadline, the result is preserved.
     *
     * <p>The timeout completes the returned {@code AsyncOutcome} on the JDK's shared
     * delay-scheduler thread, so later operations without an executor may run on that thread. Give
     * them an executor if they take long or block.
     *
     * <p>Any non-negative duration is accepted. One too long for a {@code long} of nanoseconds
     * (about 292 years) is treated as that maximum.
     *
     * @param duration the maximum time to wait (must not be null or negative)
     * @param timeoutCause the cause to use if the timeout expires (must not be null)
     * @return a new {@code AsyncOutcome<T>} that completes with the original result or the timeout cause
     * @throws NullPointerException if {@code duration} or {@code timeoutCause} is null
     * @throws IllegalArgumentException if {@code duration} is negative
     *
     * <pre>{@code
     * // Completes before timeout — original result preserved
     * AsyncOutcome<String> fast = AsyncOutcome.success("done");
     * AsyncOutcome<String> withTimeout = fast.timeout(
     *     Duration.ofSeconds(5), Cause.of("timed out"));
     * // withTimeout resolves to Success("done")
     *
     * // Slow computation — times out
     * Executor executor = Executors.newSingleThreadExecutor();
     * AsyncOutcome<String> slow = AsyncOutcome.supply(() -> {
     *     try { Thread.sleep(10_000); } catch (InterruptedException e) { throw new RuntimeException(e); }
     *     return "done";
     * }, executor);
     * AsyncOutcome<String> bounded = slow.timeout(
     *     Duration.ofMillis(100), Cause.of("operation timed out"));
     * // bounded resolves to Failure(Cause("operation timed out"))
     * }</pre>
     */
    public AsyncOutcome<T> timeout(Duration duration, Cause timeoutCause) {
        Objects.requireNonNull(duration, "duration must not be null");
        if (duration.isNegative()) {
            throw new IllegalArgumentException("duration must not be negative");
        }
        Objects.requireNonNull(timeoutCause, "timeoutCause must not be null");
        return new AsyncOutcome<>(future.copy()
            .completeOnTimeout(Outcome.failure(timeoutCause), toNanosClamped(duration), TimeUnit.NANOSECONDS));
    }

    // --- Side effects ---

    /**
     * Executes {@code action} with the success value if this is a {@code Success}.
     *
     * <p>Short-circuits on {@code Failure} — the action is not invoked. The resolved
     * {@code Outcome} is preserved unless the action throws, in which case the result is
     * {@code Failure(Cause.of(throwable))}.
     *
     * <p>This is intended for side effects such as logging or metrics. The return type is
     * {@code AsyncOutcome<T>} (same type), enabling fluent chaining.
     *
     * @param action the action to execute on the success value (must not be null)
     * @return a new {@code AsyncOutcome<T>} preserving the original result (unless action throws)
     * @throws NullPointerException if {@code action} is null
     *
     * <pre>{@code
     * // Success path — action is invoked
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<String> peeked = ao.peek(
     *     value -> System.out.println("Got: " + value));
     * // peeked resolves to Success("hello"), prints "Got: hello"
     *
     * // Failure path — action not invoked
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("error"));
     * AsyncOutcome<String> result = failed.peek(
     *     value -> System.out.println("Got: " + value));
     * // result resolves to Failure(Cause("error")), nothing printed
     * }</pre>
     */
    public AsyncOutcome<T> peek(Outcome.CheckedConsumer<? super T> action) {
        Objects.requireNonNull(action, "action must not be null");
        return then(outcome -> outcome.peek(action));
    }

    /**
     * Executes {@code action} with the success value on the given {@code executor} if this is a
     * {@code Success}.
     *
     * <p>The action runs on the specified executor. Short-circuits on {@code Failure}. The
     * resolved {@code Outcome} is preserved unless the action throws.
     *
     * @param action the action to execute on the success value (must not be null)
     * @param executor the executor to run the action on (must not be null);
     *        a rejected task gives {@code Failure(Cause.of(rejection))}
     * @return a new {@code AsyncOutcome<T>} preserving the original result (unless action throws)
     * @throws NullPointerException if {@code action} or {@code executor} is null
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     *
     * // Success path — action runs on specified executor
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<String> peeked = ao.peek(
     *     value -> System.out.println("Got: " + value), executor);
     * // peeked resolves to Success("hello")
     *
     * // Failure path — action not invoked
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("error"));
     * AsyncOutcome<String> result = failed.peek(
     *     value -> System.out.println("Got: " + value), executor);
     * // result resolves to Failure(Cause("error"))
     * }</pre>
     */
    public AsyncOutcome<T> peek(Outcome.CheckedConsumer<? super T> action, Executor executor) {
        Objects.requireNonNull(action, "action must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        return then(outcome -> outcome.peek(action), executor);
    }

    /**
     * Executes {@code action} with the failure cause if this is a {@code Failure}.
     *
     * <p>Short-circuits on {@code Success} — the action is not invoked. The resolved
     * {@code Outcome} is preserved unless the action throws. If it throws on a {@code Failure}, the
     * original cause is kept: {@code Failure(Cause.all(originalCause, Cause.of(throwable)))}.
     *
     * <p>This is intended for side effects such as error logging or alerting.
     *
     * @param action the action to execute on the failure cause (must not be null)
     * @return a new {@code AsyncOutcome<T>} preserving the original result (unless action throws)
     * @throws NullPointerException if {@code action} is null
     *
     * <pre>{@code
     * // Failure path — action is invoked
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("not found"));
     * AsyncOutcome<String> peeked = failed.peekCause(
     *     cause -> System.err.println("Error: " + cause.message()));
     * // peeked resolves to Failure(Cause("not found")), prints "Error: not found"
     *
     * // Success path — action not invoked
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<String> result = ao.peekCause(
     *     cause -> System.err.println("Error: " + cause.message()));
     * // result resolves to Success("hello"), nothing printed
     * }</pre>
     */
    public AsyncOutcome<T> peekCause(Outcome.CheckedConsumer<? super Cause> action) {
        Objects.requireNonNull(action, "action must not be null");
        return then(observing(outcome -> outcome.peekCause(action)));
    }

    /**
     * Executes {@code action} with the failure cause on the given {@code executor} if this is a
     * {@code Failure}.
     *
     * <p>The action runs on the specified executor. Short-circuits on {@code Success}. The
     * resolved {@code Outcome} is preserved unless the action throws. If it throws on a
     * {@code Failure}, the original cause is kept, followed by {@code Cause.of(throwable)}.
     *
     * @param action the action to execute on the failure cause (must not be null)
     * @param executor the executor to run the action on (must not be null);
     *        a rejected task gives {@code Failure(Cause.of(rejection))}
     * @return a new {@code AsyncOutcome<T>} preserving the original result (unless action throws)
     * @throws NullPointerException if {@code action} or {@code executor} is null
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     *
     * // Failure path — action runs on specified executor
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("not found"));
     * AsyncOutcome<String> peeked = failed.peekCause(
     *     cause -> System.err.println("Error: " + cause.message()), executor);
     * // peeked resolves to Failure(Cause("not found"))
     *
     * // Success path — action not invoked
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<String> result = ao.peekCause(
     *     cause -> System.err.println("Error: " + cause.message()), executor);
     * // result resolves to Success("hello")
     * }</pre>
     */
    public AsyncOutcome<T> peekCause(Outcome.CheckedConsumer<? super Cause> action, Executor executor) {
        Objects.requireNonNull(action, "action must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        return then(observing(outcome -> outcome.peekCause(action)), executor);
    }

    /**
     * Executes the matching action — {@code successAction} on {@code Success}, {@code failureAction}
     * on {@code Failure}.
     *
     * <p>Exactly one of the two actions is invoked, depending on the outcome state. The resolved
     * {@code Outcome} is preserved unless the action throws. A throwing {@code successAction} gives
     * {@code Failure(Cause.of(throwable))}; a throwing {@code failureAction} keeps the original cause:
     * {@code Failure(Cause.all(originalCause, Cause.of(throwable)))}.
     *
     * <p>This is a convenience for combined {@link #peek}/{@link #peekCause} when you want to
     * handle both branches in one call.
     *
     * @param successAction the action to execute on the success value (must not be null)
     * @param failureAction the action to execute on the failure cause (must not be null)
     * @return a new {@code AsyncOutcome<T>} preserving the original result (unless action throws)
     * @throws NullPointerException if {@code successAction} or {@code failureAction} is null
     *
     * <pre>{@code
     * // Success path — successAction invoked
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<String> tapped = ao.tap(
     *     value -> System.out.println("OK: " + value),
     *     cause -> System.err.println("FAIL: " + cause.message()));
     * // tapped resolves to Success("hello"), prints "OK: hello"
     *
     * // Failure path — failureAction invoked
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("error"));
     * AsyncOutcome<String> result = failed.tap(
     *     value -> System.out.println("OK: " + value),
     *     cause -> System.err.println("FAIL: " + cause.message()));
     * // result resolves to Failure(Cause("error")), prints "FAIL: error"
     * }</pre>
     */
    public AsyncOutcome<T> tap(Outcome.CheckedConsumer<? super T> successAction,
                               Outcome.CheckedConsumer<? super Cause> failureAction) {
        Objects.requireNonNull(successAction, "successAction must not be null");
        Objects.requireNonNull(failureAction, "failureAction must not be null");
        return then(observing(outcome -> outcome.tap(successAction, failureAction)));
    }

    /**
     * Executes the matching action on the given {@code executor}.
     *
     * <p>The selected action runs on the specified executor. The resolved {@code Outcome} is
     * preserved unless the action throws. If it throws on a
     * {@code Failure}, the original cause is kept, followed by {@code Cause.of(throwable)}.
     *
     * @param successAction the action to execute on the success value (must not be null)
     * @param failureAction the action to execute on the failure cause (must not be null)
     * @param executor the executor to run the action on (must not be null);
     *        a rejected task gives {@code Failure(Cause.of(rejection))}
     * @return a new {@code AsyncOutcome<T>} preserving the original result (unless action throws)
     * @throws NullPointerException if any argument is null
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     *
     * // Success path — successAction runs on executor
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<String> tapped = ao.tap(
     *     value -> System.out.println("OK: " + value),
     *     cause -> System.err.println("FAIL: " + cause.message()),
     *     executor);
     * // tapped resolves to Success("hello")
     *
     * // Failure path — failureAction runs on executor
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("error"));
     * AsyncOutcome<String> result = failed.tap(
     *     value -> System.out.println("OK: " + value),
     *     cause -> System.err.println("FAIL: " + cause.message()),
     *     executor);
     * // result resolves to Failure(Cause("error"))
     * }</pre>
     */
    public AsyncOutcome<T> tap(Outcome.CheckedConsumer<? super T> successAction,
                               Outcome.CheckedConsumer<? super Cause> failureAction,
                               Executor executor) {
        Objects.requireNonNull(successAction, "successAction must not be null");
        Objects.requireNonNull(failureAction, "failureAction must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        return then(observing(outcome -> outcome.tap(successAction, failureAction)), executor);
    }

    // --- Recovery ---

    /**
     * Applies {@code mapper} to the failure cause if this is a {@code Failure}, wrapping the
     * result as {@code Success}.
     *
     * <p>Short-circuits on {@code Success} — the mapper is not invoked. The mapper returns a
     * plain value {@code T}, which is automatically wrapped in {@code Success}. If you need to
     * control whether the recovery produces a {@code Success} or {@code Failure}, use
     * {@link #recoverWith} or
     * {@link #recoverWithAsync} instead. Exceptions are captured as {@code Failure(Cause.of(throwable))}.
     *
     * @param mapper the function to apply to the failure cause, returning a recovery value (must not be null)
     * @return a new {@code AsyncOutcome<T>} with the recovery value as {@code Success}, or the original success
     * @throws NullPointerException if {@code mapper} is null
     *
     * <pre>{@code
     * // Failure path — recovery to default value
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("not found"));
     * AsyncOutcome<String> recovered = failed.recover(cause -> "default");
     * // recovered resolves to Success("default")
     *
     * // Success path — mapper not invoked
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<String> result = ao.recover(cause -> "default");
     * // result resolves to Success("hello")
     *
     * // Exception in mapper — captured as Failure
     * AsyncOutcome<String> failed2 = AsyncOutcome.failure(Cause.of("error"));
     * AsyncOutcome<String> threw = failed2.recover(cause -> {
     *     throw new RuntimeException("recovery failed");
     * });
     * // threw resolves to Failure(Cause.of(RuntimeException("recovery failed")))
     * }</pre>
     */
    public AsyncOutcome<T> recover(Outcome.CheckedFunction<? super Cause, ? extends T> mapper) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        return then(outcome -> outcome.recover(mapper));
    }

    /**
     * Applies {@code mapper} to the failure cause on the given {@code executor} if this is a
     * {@code Failure}, wrapping the result as {@code Success}.
     *
     * <p>The mapper runs on the specified executor. Short-circuits on {@code Success}.
     * Exceptions captured as {@code Failure(Cause.of(throwable))}.
     *
     * @param mapper the function to apply to the failure cause (must not be null)
     * @param executor the executor to run the mapper on (must not be null);
     *        a rejected task gives {@code Failure(Cause.of(rejection))}
     * @return a new {@code AsyncOutcome<T>} with the recovery value as {@code Success}, or the original success
     * @throws NullPointerException if {@code mapper} or {@code executor} is null
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     *
     * // Failure path — recovery runs on executor
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("not found"));
     * AsyncOutcome<String> recovered = failed.recover(cause -> "default", executor);
     * // recovered resolves to Success("default")
     *
     * // Success path — mapper not invoked
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<String> result = ao.recover(cause -> "default", executor);
     * // result resolves to Success("hello")
     * }</pre>
     */
    public AsyncOutcome<T> recover(Outcome.CheckedFunction<? super Cause, ? extends T> mapper, Executor executor) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        return then(outcome -> outcome.recover(mapper), executor);
    }

    /**
     * Applies {@code mapper} (returning a raw {@code CompletableFuture<T>}) to the failure cause if
     * this is a {@code Failure}, wrapping the result to preserve the CF invariant.
     *
     * <p>Short-circuits on {@code Success} — the mapper is not invoked. The returned future is
     * wrapped via {@link #of(CompletableFuture)}: its exceptional completion or cancellation is a
     * {@code Failure} and replaces the original cause, as does an exception from the mapper or a
     * null future.
     *
     * <p>The counterpart of {@link #mapAsync} for recovery. If the mapper returns an
     * {@code AsyncOutcome<T>}, use {@link #recoverWithAsync} instead.
     *
     * @param mapper the function returning a {@code CompletableFuture<T>} (must not be null)
     * @return a new {@code AsyncOutcome<T>} with the recovery value, or the original success
     * @throws NullPointerException if {@code mapper} is null
     *
     * <pre>{@code
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("primary failed"));
     * AsyncOutcome<String> recovered = failed.recoverAsync(
     *     cause -> CompletableFuture.completedFuture("fallback"));
     * // recovered resolves to Success("fallback")
     * }</pre>
     */
    public AsyncOutcome<T> recoverAsync(Outcome.CheckedFunction<? super Cause, ? extends CompletableFuture<? extends T>> mapper) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        return thenAsync(outcome -> onFailure(outcome, cause ->
            AsyncOutcome.<T>of(Objects.requireNonNull(mapper.applyChecked(cause), "mapper returned null CompletableFuture")).future));
    }

    /**
     * Applies {@code mapper} (returning a raw {@code CompletableFuture<T>}) to the failure cause on
     * the given {@code executor} if this is a {@code Failure}.
     *
     * <p>Like {@link #recoverAsync(Outcome.CheckedFunction)}, but the function runs on the specified
     * executor, not on the thread that completed the previous stage.
     *
     * @param mapper the function returning a {@code CompletableFuture<T>} (must not be null)
     * @param executor the executor to run the function on (must not be null);
     *        a rejected task gives {@code Failure(Cause.of(rejection))}
     * @return a new {@code AsyncOutcome<T>} with the recovery value, or the original success
     * @throws NullPointerException if any argument is null
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     *
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("primary failed"));
     * AsyncOutcome<String> recovered = failed.recoverAsync(
     *     cause -> CompletableFuture.completedFuture("fallback"), executor);
     * // recovered resolves to Success("fallback")
     * }</pre>
     */
    public AsyncOutcome<T> recoverAsync(Outcome.CheckedFunction<? super Cause, ? extends CompletableFuture<? extends T>> mapper, Executor executor) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        return thenAsync(outcome -> onFailure(outcome, cause ->
            AsyncOutcome.<T>of(Objects.requireNonNull(mapper.applyChecked(cause), "mapper returned null CompletableFuture")).future), executor);
    }

    /**
     * Applies {@code mapper} (returning {@code Outcome<T>}) to the failure cause if this is a
     * {@code Failure}, flattening the result.
     *
     * <p>Short-circuits on {@code Success} — the mapper is not invoked. The mapper decides whether the
     * recovery succeeds. If it throws or returns null, the new exception replaces the original
     * cause, as in {@link Outcome#recoverWith(Outcome.CheckedFunction)}.
     *
     * <p>If the mapper returns an {@code AsyncOutcome<T>}, use {@link #recoverWithAsync} instead.
     *
     * @param mapper the function returning an {@code Outcome<T>} for recovery (must not be null)
     * @return a new {@code AsyncOutcome<T>} with the mapper's result, or the original success
     * @throws NullPointerException if {@code mapper} is null
     *
     * <pre>{@code
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("not found"));
     * AsyncOutcome<String> recovered = failed.recoverWith(
     *     cause -> cause.message().equals("not found") ? Outcome.success("default") : Outcome.failure(cause));
     * // recovered resolves to Success("default")
     * }</pre>
     */
    public AsyncOutcome<T> recoverWith(Outcome.CheckedFunction<? super Cause, ? extends Outcome<? extends T>> mapper) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        return then(outcome -> outcome.recoverWith(mapper));
    }

    /**
     * Applies {@code mapper} (returning {@code Outcome<T>}) to the failure cause on the given
     * {@code executor} if this is a {@code Failure}, flattening the result.
     *
     * <p>Like {@link #recoverWith(Outcome.CheckedFunction)}, but the function runs on the specified
     * executor, not on the thread that completed the previous stage.
     *
     * @param mapper the function returning an {@code Outcome<T>} for recovery (must not be null)
     * @param executor the executor to run the function on (must not be null);
     *        a rejected task gives {@code Failure(Cause.of(rejection))}
     * @return a new {@code AsyncOutcome<T>} with the mapper's result, or the original success
     * @throws NullPointerException if any argument is null
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     *
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("not found"));
     * AsyncOutcome<String> recovered = failed.recoverWith(
     *     cause -> cause.message().equals("not found") ? Outcome.success("default") : Outcome.failure(cause), executor);
     * // recovered resolves to Success("default")
     * }</pre>
     */
    public AsyncOutcome<T> recoverWith(Outcome.CheckedFunction<? super Cause, ? extends Outcome<? extends T>> mapper, Executor executor) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        return then(outcome -> outcome.recoverWith(mapper), executor);
    }

    /**
     * Applies {@code mapper} (returning {@code AsyncOutcome<T>}) to the failure cause if this is a
     * {@code Failure}, flattening the result.
     *
     * <p>Short-circuits on {@code Success}. Unlike {@link #recover}, which always produces
     * {@code Success}, this method gives the mapper full control — it can return either
     * {@code Success} or {@code Failure}. This is useful for conditional recovery or async
     * fallback operations. Exceptions are captured as {@code Failure(Cause.of(throwable))}.
     *
     * <p>If the mapper returns a synchronous {@code Outcome<T>}, use {@link #recoverWith} instead;
     * if it returns a raw {@code CompletableFuture<T>}, use {@link #recoverAsync}.
     *
     * @param mapper the function returning an {@code AsyncOutcome<T>} for recovery (must not be null)
     * @return a new {@code AsyncOutcome<T>} with the recovery result, or the original success
     * @throws NullPointerException if {@code mapper} is null
     *
     * <pre>{@code
     * // Failure path — async recovery
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("primary failed"));
     * AsyncOutcome<String> recovered = failed.recoverWithAsync(
     *     cause -> AsyncOutcome.success("fallback value"));
     * // recovered resolves to Success("fallback value")
     *
     * // Success path — mapper not invoked
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<String> result = ao.recoverWithAsync(
     *     cause -> AsyncOutcome.success("fallback"));
     * // result resolves to Success("hello")
     *
     * // Conditional recovery — mapper can return Failure
     * AsyncOutcome<String> failed2 = AsyncOutcome.failure(Cause.of("fatal"));
     * AsyncOutcome<String> conditional = failed2.recoverWithAsync(cause -> {
     *     if (cause.message().contains("fatal")) {
     *         return AsyncOutcome.failure(cause); // not recoverable
     *     }
     *     return AsyncOutcome.success("recovered");
     * });
     * // conditional resolves to Failure(Cause("fatal"))
     * }</pre>
     */
    public AsyncOutcome<T> recoverWithAsync(Outcome.CheckedFunction<? super Cause, ? extends AsyncOutcome<? extends T>> mapper) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        return thenAsync(outcome -> onFailure(outcome, cause ->
            inner(mapper.applyChecked(cause), "mapper returned null AsyncOutcome")));
    }

    /**
     * Applies {@code mapper} (returning {@code AsyncOutcome<T>}) on the given {@code executor} if
     * this is a {@code Failure}, flattening the result.
     *
     * <p>The mapper is invoked on the specified executor. Short-circuits on {@code Success}.
     * Exceptions captured as {@code Failure(Cause.of(throwable))}.
     *
     * @param mapper the function returning an {@code AsyncOutcome<T>} for recovery (must not be null)
     * @param executor the executor to run the mapper on (must not be null);
     *        a rejected task gives {@code Failure(Cause.of(rejection))}
     * @return a new {@code AsyncOutcome<T>} with the recovery result, or the original success
     * @throws NullPointerException if {@code mapper} or {@code executor} is null
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     *
     * // Failure path — async recovery on executor
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("primary failed"));
     * AsyncOutcome<String> recovered = failed.recoverWithAsync(
     *     cause -> AsyncOutcome.success("fallback value"), executor);
     * // recovered resolves to Success("fallback value")
     *
     * // Success path — mapper not invoked
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<String> result = ao.recoverWithAsync(
     *     cause -> AsyncOutcome.success("fallback"), executor);
     * // result resolves to Success("hello")
     * }</pre>
     */
    public AsyncOutcome<T> recoverWithAsync(Outcome.CheckedFunction<? super Cause, ? extends AsyncOutcome<? extends T>> mapper, Executor executor) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        return thenAsync(outcome -> onFailure(outcome, cause ->
            inner(mapper.applyChecked(cause), "mapper returned null AsyncOutcome")), executor);
    }

    /**
     * Invokes {@code supplier} to produce a fallback {@code AsyncOutcome<T>} if this is a
     * {@code Failure}.
     *
     * <p>Short-circuits on {@code Success} — the supplier is not invoked. Unlike
     * {@link #recoverWithAsync}, the supplier does not receive the failure cause — use this when the
     * fallback does not depend on the error. Exceptions from the supplier are captured as
     * {@code Failure(Cause.of(throwable))}.
     *
     * @param supplier the supplier producing a fallback {@code AsyncOutcome} (must not be null)
     * @return a new {@code AsyncOutcome<T>} with the fallback result, or the original success
     * @throws NullPointerException if {@code supplier} is null
     *
     * <pre>{@code
     * // Failure path — fallback used
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("primary failed"));
     * AsyncOutcome<String> result = failed.orElse(
     *     () -> AsyncOutcome.success("fallback"));
     * // result resolves to Success("fallback")
     *
     * // Success path — supplier not invoked
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<String> same = ao.orElse(
     *     () -> AsyncOutcome.success("fallback"));
     * // same resolves to Success("hello")
     *
     * // Chaining multiple fallbacks
     * AsyncOutcome<String> result2 = AsyncOutcome.<String>failure(Cause.of("err1"))
     *     .orElse(() -> AsyncOutcome.failure(Cause.of("err2")))
     *     .orElse(() -> AsyncOutcome.success("third attempt"));
     * // result2 resolves to Success("third attempt")
     * }</pre>
     */
    public AsyncOutcome<T> orElse(Outcome.CheckedSupplier<? extends AsyncOutcome<? extends T>> supplier) {
        Objects.requireNonNull(supplier, "supplier must not be null");
        return thenAsync(outcome -> onFailure(outcome, cause ->
            inner(supplier.getChecked(), "supplier returned null AsyncOutcome")));
    }

    /**
     * Invokes {@code supplier} on the given {@code executor} to produce a fallback
     * {@code AsyncOutcome<T>} if this is a {@code Failure}.
     *
     * <p>The supplier is invoked on the specified executor. Short-circuits on {@code Success}.
     * Exceptions from the supplier are captured as {@code Failure(Cause.of(throwable))}.
     *
     * @param supplier the supplier producing a fallback {@code AsyncOutcome} (must not be null)
     * @param executor the executor to run the supplier on (must not be null);
     *        a rejected task gives {@code Failure(Cause.of(rejection))}
     * @return a new {@code AsyncOutcome<T>} with the fallback result, or the original success
     * @throws NullPointerException if {@code supplier} or {@code executor} is null
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     *
     * // Failure path — fallback runs on executor
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("primary failed"));
     * AsyncOutcome<String> result = failed.orElse(
     *     () -> AsyncOutcome.success("fallback"), executor);
     * // result resolves to Success("fallback")
     *
     * // Success path — supplier not invoked
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<String> same = ao.orElse(
     *     () -> AsyncOutcome.success("fallback"), executor);
     * // same resolves to Success("hello")
     * }</pre>
     */
    public AsyncOutcome<T> orElse(Outcome.CheckedSupplier<? extends AsyncOutcome<? extends T>> supplier, Executor executor) {
        Objects.requireNonNull(supplier, "supplier must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        return thenAsync(outcome -> onFailure(outcome, cause ->
            inner(supplier.getChecked(), "supplier returned null AsyncOutcome")), executor);
    }

    /**
     * Returns the result of {@code other} if this is a {@code Failure}.
     *
     * <p>{@code other} is used only on {@code Failure}, but being an {@code AsyncOutcome} it is
     * already running. Use {@link #orElse(Outcome.CheckedSupplier)} to start the fallback only when
     * it is needed.
     *
     * @param other the fallback {@code AsyncOutcome} (must not be null)
     * @return a new {@code AsyncOutcome<T>} with the result of {@code other}, or the original success
     * @throws NullPointerException if {@code other} is null
     *
     * <pre>{@code
     * AsyncOutcome<String> cached = AsyncOutcome.success("cached");
     *
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("primary failed"));
     * AsyncOutcome<String> result = failed.orElse(cached);
     * // result resolves to Success("cached")
     *
     * AsyncOutcome<String> same = AsyncOutcome.success("hello").orElse(cached);
     * // same resolves to Success("hello")
     * }</pre>
     */
    public AsyncOutcome<T> orElse(AsyncOutcome<? extends T> other) {
        Objects.requireNonNull(other, "other must not be null");
        AsyncOutcome<T> fallback = narrow(other);
        return thenAsync(outcome -> onFailure(outcome, cause -> fallback.future));
    }

    // --- Terminal operations ---

    /**
     * Maps both branches to a common type {@code R} (catamorphism).
     *
     * <p>{@code failureMapper} is applied to the cause on {@code Failure};
     * {@code successMapper} is applied to the value on {@code Success}. Both mappers produce
     * a value of type {@code R} which is wrapped as {@code Success(R)}. Exceptions are captured
     * as {@code Failure(Cause.of(throwable))}.
     *
     * <p><strong>Note:</strong> {@code fold} returns {@code AsyncOutcome<R>}, not {@code R}.
     * Use {@link #join()} after {@code fold} to extract the final value.
     *
     * @param failureMapper the function to apply on {@code Failure} (must not be null)
     * @param successMapper the function to apply on {@code Success} (must not be null)
     * @param <R> the common result type
     * @return a new {@code AsyncOutcome<R>} containing the mapped result
     * @throws NullPointerException if {@code failureMapper} or {@code successMapper} is null
     *
     * <pre>{@code
     * // Success path — successMapper applied
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<String> folded = ao.fold(
     *     cause -> "error: " + cause.message(),
     *     value -> "ok: " + value);
     * // folded resolves to Success("ok: hello")
     *
     * // Failure path — failureMapper applied
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("not found"));
     * AsyncOutcome<String> result = failed.fold(
     *     cause -> "error: " + cause.message(),
     *     value -> "ok: " + value);
     * // result resolves to Success("error: not found")
     * }</pre>
     */
    public <R> AsyncOutcome<R> fold(
            Outcome.CheckedFunction<? super Cause, ? extends R> failureMapper,
            Outcome.CheckedFunction<? super T, ? extends R> successMapper) {
        Objects.requireNonNull(failureMapper, "failureMapper must not be null");
        Objects.requireNonNull(successMapper, "successMapper must not be null");
        return then(outcome -> Outcome.success(outcome.<R>fold(failureMapper, successMapper)));
    }

    /**
     * Maps both branches to a common type {@code R} on the given {@code executor}.
     *
     * <p>The selected mapper runs on the specified executor. Exceptions are captured as
     * {@code Failure(Cause.of(throwable))}.
     *
     * @param failureMapper the function to apply on {@code Failure} (must not be null)
     * @param successMapper the function to apply on {@code Success} (must not be null)
     * @param executor the executor to run the mapper on (must not be null);
     *        a rejected task gives {@code Failure(Cause.of(rejection))}
     * @param <R> the common result type
     * @return a new {@code AsyncOutcome<R>} containing the mapped result
     * @throws NullPointerException if any argument is null
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     *
     * // Success path — runs on executor
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<String> folded = ao.fold(
     *     cause -> "error: " + cause.message(),
     *     value -> "ok: " + value,
     *     executor);
     * // folded resolves to Success("ok: hello")
     *
     * // Failure path — runs on executor
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("not found"));
     * AsyncOutcome<String> result = failed.fold(
     *     cause -> "error: " + cause.message(),
     *     value -> "ok: " + value,
     *     executor);
     * // result resolves to Success("error: not found")
     * }</pre>
     */
    public <R> AsyncOutcome<R> fold(
            Outcome.CheckedFunction<? super Cause, ? extends R> failureMapper,
            Outcome.CheckedFunction<? super T, ? extends R> successMapper,
            Executor executor) {
        Objects.requireNonNull(failureMapper, "failureMapper must not be null");
        Objects.requireNonNull(successMapper, "successMapper must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        return then(outcome -> Outcome.success(outcome.<R>fold(failureMapper, successMapper)), executor);
    }

    /**
     * Returns {@code true} if the result is known, without blocking.
     *
     * <p>Once it returns {@code true}, {@link #join()} returns immediately. A {@code Failure} is a
     * result too.
     *
     * @return {@code true} if this {@code AsyncOutcome} has resolved to a success or a failure
     *
     * <pre>{@code
     * AsyncOutcome.Promise<String> promise = AsyncOutcome.promise();
     * boolean before = promise.outcome().isDone(); // false
     * promise.succeed("hello");
     * boolean after = promise.outcome().isDone(); // true
     * }</pre>
     */
    public boolean isDone() {
        return future.isDone();
    }

    /**
     * Blocks until completion and returns the resolved {@code Outcome<T>}.
     *
     * <p>Never throws and never returns null, also when a source future was cancelled or failed or
     * an executor rejected the task: all of these are a {@code Failure}. It waits without a limit
     * for a computation that never completes; use {@link #join(java.time.Duration)} to bound it.
     *
     * @return the resolved {@code Outcome<T>} — either {@code Success} or {@code Failure}
     *
     * <pre>{@code
     * // Success path
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * Outcome<String> result = ao.join();
     * // result is Success("hello")
     *
     * // Failure path
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("error"));
     * Outcome<String> failResult = failed.join();
     * // failResult is Failure(Cause("error"))
     * }</pre>
     */
    public Outcome<T> join() {
        return future.join();
    }

    /**
     * Blocks up to {@code timeout} and returns the resolved {@code Outcome<T>}.
     *
     * <p>Never throws for a failed, cancelled or rejected computation:
     *
     * <ul>
     *   <li>Timeout → {@code Failure(Cause.of("Timeout after " + timeout))}</li>
     *   <li>Interruption → re-interrupts thread, returns {@code Failure(Cause.of(e))}</li>
     * </ul>
     *
     * <p>A zero or negative timeout does not wait: it returns the result if there is one, else the
     * timeout failure. A timeout too long for a {@code long} of nanoseconds (about 292 years) is
     * treated as that maximum.
     *
     * @param timeout the maximum time to wait (must not be null)
     * @return the resolved {@code Outcome<T>}, or a timeout/error {@code Failure}
     * @throws NullPointerException if {@code timeout} is null
     *
     * <pre>{@code
     * // Completes before timeout
     * AsyncOutcome<String> fast = AsyncOutcome.success("done");
     * Outcome<String> result = fast.join(Duration.ofSeconds(5));
     * // result is Success("done")
     *
     * // Times out
     * Executor executor = Executors.newSingleThreadExecutor();
     * AsyncOutcome<String> slow = AsyncOutcome.supply(() -> {
     *     try { Thread.sleep(10_000); } catch (InterruptedException e) { throw new RuntimeException(e); }
     *     return "done";
     * }, executor);
     * Outcome<String> timedOut = slow.join(Duration.ofMillis(100));
     * // timedOut is Failure(Cause("Timeout after PT0.1S"))
     * }</pre>
     */
    public Outcome<T> join(Duration timeout) {
        Objects.requireNonNull(timeout, "timeout must not be null");
        try {
            if (timeout.isZero() || timeout.isNegative()) {
                Outcome<T> now = future.getNow(null);
                return now != null ? now : timedOut(timeout);
            }
            return future.get(toNanosClamped(timeout), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            return timedOut(timeout);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return captured(e);
        } catch (ExecutionException e) {
            // Unreachable while the invariant of `future` holds; get() declares it.
            return captured(unwrap(e));
        }
    }

    // --- Conversions ---

    /**
     * Returns a {@code CompletableFuture<Outcome<T>>} that completes with this outcome.
     *
     * <p>This is a <em>lossless</em> conversion — the full {@code Outcome<T>} (including
     * the {@link Cause} on failure) is preserved in the future's result type. The CF never
     * completes exceptionally by itself.
     *
     * <p>Every call returns an independent copy: cancelling, completing or obtruding it affects
     * neither this {@code AsyncOutcome} nor anything derived from it.
     *
     * <p>Use this when you need to interop with APIs that accept {@code CompletableFuture}.
     * For a lossy conversion that unwraps the outcome, see {@link #toCompletionStage()} and
     * {@link #toValueFuture()}.
     *
     * @return an independent copy of the underlying {@code CompletableFuture<Outcome<T>>}
     *
     * <pre>{@code
     * // Lossless — Outcome is preserved in the CF
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * CompletableFuture<Outcome<String>> cf = ao.toCompletableFuture();
     * Outcome<String> result = cf.join();
     * // result is Success("hello")
     *
     * // Failure is also preserved losslessly
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("error"));
     * CompletableFuture<Outcome<String>> failedCf = failed.toCompletableFuture();
     * Outcome<String> failResult = failedCf.join();
     * // failResult is Failure(Cause("error"))
     * }</pre>
     */
    public CompletableFuture<Outcome<T>> toCompletableFuture() {
        return future.copy();
    }

    /**
     * Returns a {@code CompletionStage<T>} that completes normally with the success value, or
     * completes exceptionally with {@link CauseException} wrapping the cause on {@code Failure}.
     *
     * <p>This is a <em>lossy</em> conversion — the structured {@link Cause} is wrapped in a
     * {@link CauseException} and delivered via exceptional completion. Use
     * {@link #toCompletableFuture()} for a lossless alternative.
     *
     * <p>This is the standard interop bridge for third-party APIs expecting
     * {@code CompletionStage<T>}. Unlike {@link #toCompletableFuture()}, which exposes the raw
     * {@code CompletableFuture<Outcome<T>>}, this method unwraps the {@code Outcome<T>} layer.
     *
     * <p><strong>Note:</strong> This method exists on {@code AsyncOutcome} only, not on
     * {@code Outcome}.
     *
     * @return a {@code CompletionStage<T>} completing normally or exceptionally
     *
     * <pre>{@code
     * // Success path — completes normally with the value
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * CompletionStage<String> stage = ao.toCompletionStage();
     * String value = stage.toCompletableFuture().join();
     * // value is "hello"
     *
     * // Failure path — completes exceptionally with CauseException
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("not found"));
     * CompletionStage<String> failedStage = failed.toCompletionStage();
     * // failedStage.toCompletableFuture().join() throws
     * //   CompletionException wrapping CauseException(Cause("not found"))
     * }</pre>
     */
    public CompletionStage<T> toCompletionStage() {
        return future.thenCompose(outcome -> {
            if (outcome.isSuccess()) {
                T value = ((Outcome.Success<T>) outcome).value();
                return CompletableFuture.completedFuture(value);
            } else {
                Cause cause = ((Outcome.Failure<T>) outcome).cause();
                return CompletableFuture.failedFuture(new CauseException(cause));
            }
        });
    }

    /**
     * Returns a {@code CompletableFuture<T>} that completes normally with the success value, or
     * exceptionally with {@link Cause#toThrowable()} on {@code Failure}: the original exception, or a
     * {@link CauseException} if the cause has none.
     *
     * <p>Meant for code that still works with {@code CompletableFuture} and tells failures apart by
     * the type of the exception. As with any derived future, {@code get()} and {@code join()}
     * throw the exception wrapped, and a dependent stage such as {@code exceptionally} receives it
     * inside a {@link java.util.concurrent.CompletionException}.
     *
     * <p>The way back from {@link #of(CompletableFuture)}: a value and an original exception come out
     * again; of a {@link CauseException} whose cause has an exception, that exception. A cancelled source gives an exceptional completion with the
     * {@link java.util.concurrent.CancellationException} as cause; {@code isCancelled()} is false.
     *
     * <p>This is a <em>lossy</em> conversion: of a cause with an exception only the exception is
     * kept. Use {@link #toCompletableFuture()} for a lossless alternative, or
     * {@link #toCompletionStage()} to keep the {@link Cause}. Each call returns an independent
     * future; completing or cancelling it does not affect this {@code AsyncOutcome}.
     *
     * @return a {@code CompletableFuture<T>} completing normally or exceptionally
     *
     * <pre>{@code
     * // Success path — completes normally with the value
     * String value = AsyncOutcome.success("hello").toValueFuture().join();
     * // value is "hello"
     *
     * // Failure path — the original exception
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of(new IOException("disk full")));
     * CompletableFuture<String> future = failed.toValueFuture();
     * // future.get() throws ExecutionException caused by the IOException
     * }</pre>
     */
    public CompletableFuture<T> toValueFuture() {
        return future.thenCompose(outcome -> outcome instanceof Outcome.Failure<T> failure
            ? CompletableFuture.failedFuture(failure.cause().toThrowable())
            : CompletableFuture.completedFuture(outcome.get()));
    }

    // --- Static combinators ---

    /**
     * Combines two {@code AsyncOutcome}s in parallel, fail-fast: a {@code Failure} of any
     * input is the result at once, without waiting for the others.
     *
     * <p>The first input to fail decides the result. Among inputs that have already failed when
     * this method is called, the leftmost wins. The other inputs keep running, nothing is
     * cancelled. If all succeed, the values are in input order.
     *
     * @param ao1 the first {@code AsyncOutcome} (must not be null)
     * @param ao2 the second {@code AsyncOutcome} (must not be null)
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @return {@code AsyncOutcome} resolving to {@code Success(Tuple2(v1, v2))} or the first {@code Failure}
     *
     * <pre>{@code
     * // All succeed — combined into a tuple
     * AsyncOutcome<Tuple2<String, Integer>> both = AsyncOutcome.zip(
     *     AsyncOutcome.success("hello"), AsyncOutcome.success(42));
     * // both resolves to Success(Tuple2("hello", 42))
     *
     * // One fails — its failure is returned at once
     * AsyncOutcome<Tuple2<String, Integer>> failed = AsyncOutcome.zip(
     *     AsyncOutcome.failure(Cause.of("err1")), AsyncOutcome.success(42));
     * // failed resolves to Failure(Cause("err1"))
     * }</pre>
     */
    public static <T1, T2> AsyncOutcome<Tuple2<T1, T2>> zip(
            AsyncOutcome<? extends T1> ao1, AsyncOutcome<? extends T2> ao2) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        return failFast(
            () -> Outcome.zip(now(ao1), now(ao2)),
            Arrays.asList(ao1, ao2));
    }

    /**
     * Combines three {@code AsyncOutcome}s in parallel, fail-fast: a {@code Failure} of any
     * input is the result at once, without waiting for the others.
     *
     * @param ao1 the first {@code AsyncOutcome} (must not be null)
     * @param ao2 the second {@code AsyncOutcome} (must not be null)
     * @param ao3 the third {@code AsyncOutcome} (must not be null)
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @return {@code AsyncOutcome} resolving to {@code Success(Tuple3(v1..v3))} or the first {@code Failure}
     *
     * <pre>{@code
     * AsyncOutcome<Tuple3<String, Integer, Boolean>> triple = AsyncOutcome.zip(
     *     AsyncOutcome.success("a"),
     *     AsyncOutcome.success(1),
     *     AsyncOutcome.success(true));
     * // triple resolves to Success(Tuple3("a", 1, true))
     * }</pre>
     */
    public static <T1, T2, T3> AsyncOutcome<Tuple3<T1, T2, T3>> zip(
            AsyncOutcome<? extends T1> ao1, AsyncOutcome<? extends T2> ao2, AsyncOutcome<? extends T3> ao3) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        return failFast(
            () -> Outcome.zip(now(ao1), now(ao2), now(ao3)),
            Arrays.asList(ao1, ao2, ao3));
    }

    /**
     * Combines four {@code AsyncOutcome}s in parallel, fail-fast: a {@code Failure} of any
     * input is the result at once, without waiting for the others.
     *
     * @param ao1 the first {@code AsyncOutcome} (must not be null)
     * @param ao2 the second {@code AsyncOutcome} (must not be null)
     * @param ao3 the third {@code AsyncOutcome} (must not be null)
     * @param ao4 the fourth {@code AsyncOutcome} (must not be null)
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @param <T4> the type of the fourth value
     * @return {@code AsyncOutcome} resolving to {@code Success(Tuple4(v1..v4))} or the first {@code Failure}
     *
     * <pre>{@code
     * AsyncOutcome<Tuple4<String, Integer, Boolean, Double>> quad = AsyncOutcome.zip(
     *     AsyncOutcome.success("a"), AsyncOutcome.success(1),
     *     AsyncOutcome.success(true), AsyncOutcome.success(3.14));
     * // quad resolves to Success(Tuple4("a", 1, true, 3.14))
     * }</pre>
     */
    public static <T1, T2, T3, T4> AsyncOutcome<Tuple4<T1, T2, T3, T4>> zip(
            AsyncOutcome<? extends T1> ao1, AsyncOutcome<? extends T2> ao2,
            AsyncOutcome<? extends T3> ao3, AsyncOutcome<? extends T4> ao4) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        Objects.requireNonNull(ao4, "ao4 must not be null");
        return failFast(
            () -> Outcome.zip(now(ao1), now(ao2), now(ao3), now(ao4)),
            Arrays.asList(ao1, ao2, ao3, ao4));
    }

    /**
     * Combines five {@code AsyncOutcome}s in parallel, fail-fast: a {@code Failure} of any
     * input is the result at once, without waiting for the others.
     *
     * @param ao1 the first {@code AsyncOutcome} (must not be null)
     * @param ao2 the second {@code AsyncOutcome} (must not be null)
     * @param ao3 the third {@code AsyncOutcome} (must not be null)
     * @param ao4 the fourth {@code AsyncOutcome} (must not be null)
     * @param ao5 the fifth {@code AsyncOutcome} (must not be null)
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @param <T4> the type of the fourth value
     * @param <T5> the type of the fifth value
     * @return {@code AsyncOutcome} resolving to {@code Success(Tuple5(v1..v5))} or the first {@code Failure}
     *
     * <pre>{@code
     * AsyncOutcome<Tuple5<String, String, String, String, String>> five = AsyncOutcome.zip(
     *     AsyncOutcome.success("a"), AsyncOutcome.success("b"),
     *     AsyncOutcome.success("c"), AsyncOutcome.success("d"),
     *     AsyncOutcome.success("e"));
     * // five resolves to Success(Tuple5("a", "b", "c", "d", "e"))
     * }</pre>
     */
    public static <T1, T2, T3, T4, T5> AsyncOutcome<Tuple5<T1, T2, T3, T4, T5>> zip(
            AsyncOutcome<? extends T1> ao1, AsyncOutcome<? extends T2> ao2, AsyncOutcome<? extends T3> ao3,
            AsyncOutcome<? extends T4> ao4, AsyncOutcome<? extends T5> ao5) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        Objects.requireNonNull(ao4, "ao4 must not be null");
        Objects.requireNonNull(ao5, "ao5 must not be null");
        return failFast(
            () -> Outcome.zip(now(ao1), now(ao2), now(ao3), now(ao4),
                now(ao5)),
            Arrays.asList(ao1, ao2, ao3, ao4, ao5));
    }

    /**
     * Combines six {@code AsyncOutcome}s in parallel, fail-fast: a {@code Failure} of any
     * input is the result at once, without waiting for the others.
     *
     * @param ao1 the first {@code AsyncOutcome} (must not be null)
     * @param ao2 the second {@code AsyncOutcome} (must not be null)
     * @param ao3 the third {@code AsyncOutcome} (must not be null)
     * @param ao4 the fourth {@code AsyncOutcome} (must not be null)
     * @param ao5 the fifth {@code AsyncOutcome} (must not be null)
     * @param ao6 the sixth {@code AsyncOutcome} (must not be null)
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @param <T4> the type of the fourth value
     * @param <T5> the type of the fifth value
     * @param <T6> the type of the sixth value
     * @return {@code AsyncOutcome} resolving to {@code Success(Tuple6(v1..v6))} or the first {@code Failure}
     *
     * <pre>{@code
     * AsyncOutcome<Tuple6<String, String, String, String, String, String>> six =
     *     AsyncOutcome.zip(
     *         AsyncOutcome.success("a"), AsyncOutcome.success("b"),
     *         AsyncOutcome.success("c"), AsyncOutcome.success("d"),
     *         AsyncOutcome.success("e"), AsyncOutcome.success("f"));
     * // six resolves to Success(Tuple6("a", "b", "c", "d", "e", "f"))
     * }</pre>
     */
    public static <T1, T2, T3, T4, T5, T6> AsyncOutcome<Tuple6<T1, T2, T3, T4, T5, T6>> zip(
            AsyncOutcome<? extends T1> ao1, AsyncOutcome<? extends T2> ao2, AsyncOutcome<? extends T3> ao3,
            AsyncOutcome<? extends T4> ao4, AsyncOutcome<? extends T5> ao5, AsyncOutcome<? extends T6> ao6) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        Objects.requireNonNull(ao4, "ao4 must not be null");
        Objects.requireNonNull(ao5, "ao5 must not be null");
        Objects.requireNonNull(ao6, "ao6 must not be null");
        return failFast(
            () -> Outcome.zip(now(ao1), now(ao2), now(ao3), now(ao4),
                now(ao5), now(ao6)),
            Arrays.asList(ao1, ao2, ao3, ao4, ao5, ao6));
    }

    /**
     * Combines seven {@code AsyncOutcome}s in parallel, fail-fast: a {@code Failure} of any
     * input is the result at once, without waiting for the others.
     *
     * @param ao1 the first {@code AsyncOutcome} (must not be null)
     * @param ao2 the second {@code AsyncOutcome} (must not be null)
     * @param ao3 the third {@code AsyncOutcome} (must not be null)
     * @param ao4 the fourth {@code AsyncOutcome} (must not be null)
     * @param ao5 the fifth {@code AsyncOutcome} (must not be null)
     * @param ao6 the sixth {@code AsyncOutcome} (must not be null)
     * @param ao7 the seventh {@code AsyncOutcome} (must not be null)
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @param <T4> the type of the fourth value
     * @param <T5> the type of the fifth value
     * @param <T6> the type of the sixth value
     * @param <T7> the type of the seventh value
     * @return {@code AsyncOutcome} resolving to {@code Success(Tuple7(v1..v7))} or the first {@code Failure}
     *
     * <pre>{@code
     * AsyncOutcome<Tuple7<String, String, String, String, String, String, String>> seven =
     *     AsyncOutcome.zip(
     *         AsyncOutcome.success("a"), AsyncOutcome.success("b"),
     *         AsyncOutcome.success("c"), AsyncOutcome.success("d"),
     *         AsyncOutcome.success("e"), AsyncOutcome.success("f"),
     *         AsyncOutcome.success("g"));
     * // seven resolves to Success(Tuple7("a", "b", "c", "d", "e", "f", "g"))
     * }</pre>
     */
    public static <T1, T2, T3, T4, T5, T6, T7> AsyncOutcome<Tuple7<T1, T2, T3, T4, T5, T6, T7>> zip(
            AsyncOutcome<? extends T1> ao1, AsyncOutcome<? extends T2> ao2, AsyncOutcome<? extends T3> ao3,
            AsyncOutcome<? extends T4> ao4, AsyncOutcome<? extends T5> ao5, AsyncOutcome<? extends T6> ao6,
            AsyncOutcome<? extends T7> ao7) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        Objects.requireNonNull(ao4, "ao4 must not be null");
        Objects.requireNonNull(ao5, "ao5 must not be null");
        Objects.requireNonNull(ao6, "ao6 must not be null");
        Objects.requireNonNull(ao7, "ao7 must not be null");
        return failFast(
            () -> Outcome.zip(now(ao1), now(ao2), now(ao3), now(ao4),
                now(ao5), now(ao6), now(ao7)),
            Arrays.asList(ao1, ao2, ao3, ao4, ao5, ao6, ao7));
    }

    /**
     * Combines eight {@code AsyncOutcome}s in parallel, fail-fast: a {@code Failure} of any
     * input is the result at once, without waiting for the others.
     *
     * @param ao1 the first {@code AsyncOutcome} (must not be null)
     * @param ao2 the second {@code AsyncOutcome} (must not be null)
     * @param ao3 the third {@code AsyncOutcome} (must not be null)
     * @param ao4 the fourth {@code AsyncOutcome} (must not be null)
     * @param ao5 the fifth {@code AsyncOutcome} (must not be null)
     * @param ao6 the sixth {@code AsyncOutcome} (must not be null)
     * @param ao7 the seventh {@code AsyncOutcome} (must not be null)
     * @param ao8 the eighth {@code AsyncOutcome} (must not be null)
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @param <T4> the type of the fourth value
     * @param <T5> the type of the fifth value
     * @param <T6> the type of the sixth value
     * @param <T7> the type of the seventh value
     * @param <T8> the type of the eighth value
     * @return {@code AsyncOutcome} resolving to {@code Success(Tuple8(v1..v8))} or the first {@code Failure}
     *
     * <pre>{@code
     * AsyncOutcome<Tuple8<String, String, String, String, String, String, String, String>> eight =
     *     AsyncOutcome.zip(
     *         AsyncOutcome.success("a"), AsyncOutcome.success("b"),
     *         AsyncOutcome.success("c"), AsyncOutcome.success("d"),
     *         AsyncOutcome.success("e"), AsyncOutcome.success("f"),
     *         AsyncOutcome.success("g"), AsyncOutcome.success("h"));
     * // eight resolves to Success(Tuple8("a", "b", "c", "d", "e", "f", "g", "h"))
     * }</pre>
     */
    public static <T1, T2, T3, T4, T5, T6, T7, T8> AsyncOutcome<Tuple8<T1, T2, T3, T4, T5, T6, T7, T8>> zip(
            AsyncOutcome<? extends T1> ao1, AsyncOutcome<? extends T2> ao2, AsyncOutcome<? extends T3> ao3,
            AsyncOutcome<? extends T4> ao4, AsyncOutcome<? extends T5> ao5, AsyncOutcome<? extends T6> ao6,
            AsyncOutcome<? extends T7> ao7, AsyncOutcome<? extends T8> ao8) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        Objects.requireNonNull(ao4, "ao4 must not be null");
        Objects.requireNonNull(ao5, "ao5 must not be null");
        Objects.requireNonNull(ao6, "ao6 must not be null");
        Objects.requireNonNull(ao7, "ao7 must not be null");
        Objects.requireNonNull(ao8, "ao8 must not be null");
        return failFast(
            () -> Outcome.zip(now(ao1), now(ao2), now(ao3), now(ao4),
                now(ao5), now(ao6), now(ao7), now(ao8)),
            Arrays.asList(ao1, ao2, ao3, ao4, ao5, ao6, ao7, ao8));
    }

    /**
     * Sequences a collection of {@code AsyncOutcome}s in parallel, fail-fast: a {@code Failure}
     * of any input is the result at once, without waiting for the others.
     *
     * <p>The first input to fail decides the result. Among inputs that have already failed when
     * this method is called, the leftmost wins. The other inputs keep running, nothing is
     * cancelled. If all succeed, the values are in input order.
     * An empty input gives {@code Success} of an empty {@code Seq}.
     *
     * @param asyncOutcomes the collection of {@code AsyncOutcome}s to sequence (must not be null, elements must not be null)
     * @param <T> the type of the success values
     * @return {@code AsyncOutcome} resolving to {@code Success(Seq<T>)} or the first {@code Failure}
     *
     * <pre>{@code
     * // All succeed — values collected in order
     * AsyncOutcome<Seq<String>> ok = AsyncOutcome.sequence(
     *     List.of(AsyncOutcome.success("a"), AsyncOutcome.success("b")));
     * // ok resolves to Success(List("a", "b"))
     *
     * // One fails — its failure is returned at once
     * AsyncOutcome<Seq<String>> failed = AsyncOutcome.sequence(
     *     List.of(AsyncOutcome.success("a"), AsyncOutcome.failure(Cause.of("err"))));
     * // failed resolves to Failure(Cause("err"))
     *
     * // Empty collection — returns empty Seq
     * AsyncOutcome<Seq<String>> empty = AsyncOutcome.sequence(List.empty());
     * // empty resolves to Success(List())
     * }</pre>
     */
    public static <T> AsyncOutcome<Seq<T>> sequence(Iterable<? extends AsyncOutcome<? extends T>> asyncOutcomes) {
        ArrayList<AsyncOutcome<T>> inputs = copyOf(asyncOutcomes);
        return failFast(() -> Outcome.sequence(results(inputs)), inputs);
    }

    /**
     * Applies {@code mapper} to each element producing {@code AsyncOutcome}s, runs them in
     * parallel and sequences the results fail-fast, without waiting for the rest.
     *
     * <p>This is equivalent to mapping each element to an {@code AsyncOutcome} and then calling
     * {@link #sequence}: the first item to fail decides the result, the leftmost one if several
     * have already failed once the items are started. If the mapper throws or returns null for an
     * element, that item is a {@code Failure} and the remaining elements are not mapped; items
     * started before it keep running.
     *
     * @param elements the elements to traverse (must not be null)
     * @param mapper the function mapping each element to an {@code AsyncOutcome} (must not be null)
     * @param <A> the type of the input elements
     * @param <T> the type of the success values
     * @return {@code AsyncOutcome} resolving to {@code Success(Seq<T>)} or the first {@code Failure}
     *
     * <pre>{@code
     * // All succeed
     * AsyncOutcome<Seq<Integer>> lengths = AsyncOutcome.traverse(
     *     List.of("a", "bb", "ccc"),
     *     s -> AsyncOutcome.success(s.length()));
     * // lengths resolves to Success(List(1, 2, 3))
     *
     * // One fails — first failure returned
     * AsyncOutcome<Seq<Integer>> failed = AsyncOutcome.traverse(
     *     List.of("a", "bb"),
     *     s -> s.length() > 1
     *         ? AsyncOutcome.failure(Cause.of("too long"))
     *         : AsyncOutcome.success(s.length()));
     * // failed resolves to Failure(Cause("too long"))
     * }</pre>
     */
    public static <A, T> AsyncOutcome<Seq<T>> traverse(
            Iterable<A> elements,
            Outcome.CheckedFunction<? super A, ? extends AsyncOutcome<? extends T>> mapper) {
        // after an error the result is a failure already, do not start more work
        ArrayList<AsyncOutcome<T>> inputs = mapEach(elements, mapper, true);
        return failFast(() -> Outcome.sequence(results(inputs)), inputs);
    }

    // --- Accumulating combinators ---

    /**
     * Combines two {@code AsyncOutcome}s in parallel, accumulating ALL errors.
     *
     * <p>Unlike the fail-fast {@link #zip(AsyncOutcome, AsyncOutcome)}, this method collects
     * <em>all</em> failures into a {@link CompositeCause}. Uses {@code CompletableFuture.allOf}
     * internally — no polling. This is useful for form validation or batch operations where
     * all errors should be reported at once.
     *
     * @param ao1 the first {@code AsyncOutcome} (must not be null)
     * @param ao2 the second {@code AsyncOutcome} (must not be null)
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @return {@code Success(Tuple2(v1, v2))} if both succeed, or {@code Failure(CompositeCause)} with all errors
     *
     * <pre>{@code
     * // All succeed
     * AsyncOutcome<Tuple2<String, Integer>> both = AsyncOutcome.zipAccumulating(
     *     AsyncOutcome.success("hello"), AsyncOutcome.success(42));
     * // both resolves to Success(Tuple2("hello", 42))
     *
     * // Multiple failures — all errors accumulated
     * Cause err1 = Cause.of("name required");
     * Cause err2 = Cause.of("age required");
     * AsyncOutcome<Tuple2<String, Integer>> fail = AsyncOutcome.zipAccumulating(
     *     AsyncOutcome.failure(err1), AsyncOutcome.failure(err2));
     * // fail resolves to Failure(CompositeCause["name required", "age required"])
     * }</pre>
     */
    public static <T1, T2> AsyncOutcome<Tuple2<T1, T2>> zipAccumulating(
            AsyncOutcome<? extends T1> ao1, AsyncOutcome<? extends T2> ao2) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        return awaitAll(
            () -> Outcome.zipAccumulating(now(ao1), now(ao2)),
            Arrays.asList(ao1, ao2));
    }

    /**
     * Combines three {@code AsyncOutcome}s in parallel, accumulating ALL errors.
     *
     * @param ao1 the first {@code AsyncOutcome} (must not be null)
     * @param ao2 the second {@code AsyncOutcome} (must not be null)
     * @param ao3 the third {@code AsyncOutcome} (must not be null)
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @return {@code Success(Tuple3(v1, v2, v3))} if all succeed, or {@code Failure(CompositeCause)} with all errors
     *
     * <pre>{@code
     * AsyncOutcome<Tuple3<String, Integer, Boolean>> triple = AsyncOutcome.zipAccumulating(
     *     AsyncOutcome.success("a"), AsyncOutcome.success(1), AsyncOutcome.success(true));
     * // triple resolves to Success(Tuple3("a", 1, true))
     * }</pre>
     */
    public static <T1, T2, T3> AsyncOutcome<Tuple3<T1, T2, T3>> zipAccumulating(
            AsyncOutcome<? extends T1> ao1, AsyncOutcome<? extends T2> ao2, AsyncOutcome<? extends T3> ao3) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        return awaitAll(
            () -> Outcome.zipAccumulating(now(ao1), now(ao2), now(ao3)),
            Arrays.asList(ao1, ao2, ao3));
    }

    /**
     * Combines four {@code AsyncOutcome}s in parallel, accumulating ALL errors.
     *
     * @param ao1 the first {@code AsyncOutcome} (must not be null)
     * @param ao2 the second {@code AsyncOutcome} (must not be null)
     * @param ao3 the third {@code AsyncOutcome} (must not be null)
     * @param ao4 the fourth {@code AsyncOutcome} (must not be null)
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @param <T4> the type of the fourth value
     * @return {@code Success(Tuple4(v1..v4))} if all succeed, or {@code Failure(CompositeCause)} with all errors
     *
     * <pre>{@code
     * AsyncOutcome<Tuple4<String, String, String, String>> quad =
     *     AsyncOutcome.zipAccumulating(
     *         AsyncOutcome.success("a"), AsyncOutcome.success("b"),
     *         AsyncOutcome.success("c"), AsyncOutcome.success("d"));
     * // quad resolves to Success(Tuple4("a", "b", "c", "d"))
     * }</pre>
     */
    public static <T1, T2, T3, T4> AsyncOutcome<Tuple4<T1, T2, T3, T4>> zipAccumulating(
            AsyncOutcome<? extends T1> ao1, AsyncOutcome<? extends T2> ao2, AsyncOutcome<? extends T3> ao3, AsyncOutcome<? extends T4> ao4) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        Objects.requireNonNull(ao4, "ao4 must not be null");
        return awaitAll(
            () -> Outcome.zipAccumulating(now(ao1), now(ao2), now(ao3), now(ao4)),
            Arrays.asList(ao1, ao2, ao3, ao4));
    }

    /**
     * Combines five {@code AsyncOutcome}s in parallel, accumulating ALL errors.
     *
     * @param ao1 the first {@code AsyncOutcome} (must not be null)
     * @param ao2 the second {@code AsyncOutcome} (must not be null)
     * @param ao3 the third {@code AsyncOutcome} (must not be null)
     * @param ao4 the fourth {@code AsyncOutcome} (must not be null)
     * @param ao5 the fifth {@code AsyncOutcome} (must not be null)
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @param <T4> the type of the fourth value
     * @param <T5> the type of the fifth value
     * @return {@code Success(Tuple5(v1..v5))} if all succeed, or {@code Failure(CompositeCause)} with all errors
     *
     * <pre>{@code
     * AsyncOutcome<Tuple5<String, String, String, String, String>> five =
     *     AsyncOutcome.zipAccumulating(
     *         AsyncOutcome.success("a"), AsyncOutcome.success("b"),
     *         AsyncOutcome.success("c"), AsyncOutcome.success("d"),
     *         AsyncOutcome.success("e"));
     * // five resolves to Success(Tuple5("a", "b", "c", "d", "e"))
     * }</pre>
     */
    public static <T1, T2, T3, T4, T5> AsyncOutcome<Tuple5<T1, T2, T3, T4, T5>> zipAccumulating(
            AsyncOutcome<? extends T1> ao1, AsyncOutcome<? extends T2> ao2, AsyncOutcome<? extends T3> ao3,
            AsyncOutcome<? extends T4> ao4, AsyncOutcome<? extends T5> ao5) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        Objects.requireNonNull(ao4, "ao4 must not be null");
        Objects.requireNonNull(ao5, "ao5 must not be null");
        return awaitAll(
            () -> Outcome.zipAccumulating(now(ao1), now(ao2), now(ao3), now(ao4),
                now(ao5)),
            Arrays.asList(ao1, ao2, ao3, ao4, ao5));
    }

    /**
     * Combines six {@code AsyncOutcome}s in parallel, accumulating ALL errors.
     *
     * @param ao1 the first {@code AsyncOutcome} (must not be null)
     * @param ao2 the second {@code AsyncOutcome} (must not be null)
     * @param ao3 the third {@code AsyncOutcome} (must not be null)
     * @param ao4 the fourth {@code AsyncOutcome} (must not be null)
     * @param ao5 the fifth {@code AsyncOutcome} (must not be null)
     * @param ao6 the sixth {@code AsyncOutcome} (must not be null)
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @param <T4> the type of the fourth value
     * @param <T5> the type of the fifth value
     * @param <T6> the type of the sixth value
     * @return {@code Success(Tuple6(v1..v6))} if all succeed, or {@code Failure(CompositeCause)} with all errors
     *
     * <pre>{@code
     * AsyncOutcome<Tuple6<String, String, String, String, String, String>> six =
     *     AsyncOutcome.zipAccumulating(
     *         AsyncOutcome.success("a"), AsyncOutcome.success("b"),
     *         AsyncOutcome.success("c"), AsyncOutcome.success("d"),
     *         AsyncOutcome.success("e"), AsyncOutcome.success("f"));
     * // six resolves to Success(Tuple6("a", "b", "c", "d", "e", "f"))
     * }</pre>
     */
    public static <T1, T2, T3, T4, T5, T6> AsyncOutcome<Tuple6<T1, T2, T3, T4, T5, T6>> zipAccumulating(
            AsyncOutcome<? extends T1> ao1, AsyncOutcome<? extends T2> ao2, AsyncOutcome<? extends T3> ao3,
            AsyncOutcome<? extends T4> ao4, AsyncOutcome<? extends T5> ao5, AsyncOutcome<? extends T6> ao6) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        Objects.requireNonNull(ao4, "ao4 must not be null");
        Objects.requireNonNull(ao5, "ao5 must not be null");
        Objects.requireNonNull(ao6, "ao6 must not be null");
        return awaitAll(
            () -> Outcome.zipAccumulating(now(ao1), now(ao2), now(ao3), now(ao4),
                now(ao5), now(ao6)),
            Arrays.asList(ao1, ao2, ao3, ao4, ao5, ao6));
    }

    /**
     * Combines seven {@code AsyncOutcome}s in parallel, accumulating ALL errors.
     *
     * @param ao1 the first {@code AsyncOutcome} (must not be null)
     * @param ao2 the second {@code AsyncOutcome} (must not be null)
     * @param ao3 the third {@code AsyncOutcome} (must not be null)
     * @param ao4 the fourth {@code AsyncOutcome} (must not be null)
     * @param ao5 the fifth {@code AsyncOutcome} (must not be null)
     * @param ao6 the sixth {@code AsyncOutcome} (must not be null)
     * @param ao7 the seventh {@code AsyncOutcome} (must not be null)
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @param <T4> the type of the fourth value
     * @param <T5> the type of the fifth value
     * @param <T6> the type of the sixth value
     * @param <T7> the type of the seventh value
     * @return {@code Success(Tuple7(v1..v7))} if all succeed, or {@code Failure(CompositeCause)} with all errors
     *
     * <pre>{@code
     * AsyncOutcome<Tuple7<String, String, String, String, String, String, String>> seven =
     *     AsyncOutcome.zipAccumulating(
     *         AsyncOutcome.success("a"), AsyncOutcome.success("b"),
     *         AsyncOutcome.success("c"), AsyncOutcome.success("d"),
     *         AsyncOutcome.success("e"), AsyncOutcome.success("f"),
     *         AsyncOutcome.success("g"));
     * // seven resolves to Success(Tuple7("a", "b", "c", "d", "e", "f", "g"))
     * }</pre>
     */
    public static <T1, T2, T3, T4, T5, T6, T7> AsyncOutcome<Tuple7<T1, T2, T3, T4, T5, T6, T7>> zipAccumulating(
            AsyncOutcome<? extends T1> ao1, AsyncOutcome<? extends T2> ao2, AsyncOutcome<? extends T3> ao3,
            AsyncOutcome<? extends T4> ao4, AsyncOutcome<? extends T5> ao5, AsyncOutcome<? extends T6> ao6,
            AsyncOutcome<? extends T7> ao7) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        Objects.requireNonNull(ao4, "ao4 must not be null");
        Objects.requireNonNull(ao5, "ao5 must not be null");
        Objects.requireNonNull(ao6, "ao6 must not be null");
        Objects.requireNonNull(ao7, "ao7 must not be null");
        return awaitAll(
            () -> Outcome.zipAccumulating(now(ao1), now(ao2), now(ao3), now(ao4),
                now(ao5), now(ao6), now(ao7)),
            Arrays.asList(ao1, ao2, ao3, ao4, ao5, ao6, ao7));
    }

    /**
     * Combines eight {@code AsyncOutcome}s in parallel, accumulating ALL errors.
     *
     * @param ao1 the first {@code AsyncOutcome} (must not be null)
     * @param ao2 the second {@code AsyncOutcome} (must not be null)
     * @param ao3 the third {@code AsyncOutcome} (must not be null)
     * @param ao4 the fourth {@code AsyncOutcome} (must not be null)
     * @param ao5 the fifth {@code AsyncOutcome} (must not be null)
     * @param ao6 the sixth {@code AsyncOutcome} (must not be null)
     * @param ao7 the seventh {@code AsyncOutcome} (must not be null)
     * @param ao8 the eighth {@code AsyncOutcome} (must not be null)
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @param <T4> the type of the fourth value
     * @param <T5> the type of the fifth value
     * @param <T6> the type of the sixth value
     * @param <T7> the type of the seventh value
     * @param <T8> the type of the eighth value
     * @return {@code Success(Tuple8(v1..v8))} if all succeed, or {@code Failure(CompositeCause)} with all errors
     *
     * <pre>{@code
     * AsyncOutcome<Tuple8<String, String, String, String, String, String, String, String>> eight =
     *     AsyncOutcome.zipAccumulating(
     *         AsyncOutcome.success("a"), AsyncOutcome.success("b"),
     *         AsyncOutcome.success("c"), AsyncOutcome.success("d"),
     *         AsyncOutcome.success("e"), AsyncOutcome.success("f"),
     *         AsyncOutcome.success("g"), AsyncOutcome.success("h"));
     * // eight resolves to Success(Tuple8("a", "b", "c", "d", "e", "f", "g", "h"))
     * }</pre>
     */
    public static <T1, T2, T3, T4, T5, T6, T7, T8> AsyncOutcome<Tuple8<T1, T2, T3, T4, T5, T6, T7, T8>> zipAccumulating(
            AsyncOutcome<? extends T1> ao1, AsyncOutcome<? extends T2> ao2, AsyncOutcome<? extends T3> ao3,
            AsyncOutcome<? extends T4> ao4, AsyncOutcome<? extends T5> ao5, AsyncOutcome<? extends T6> ao6,
            AsyncOutcome<? extends T7> ao7, AsyncOutcome<? extends T8> ao8) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        Objects.requireNonNull(ao4, "ao4 must not be null");
        Objects.requireNonNull(ao5, "ao5 must not be null");
        Objects.requireNonNull(ao6, "ao6 must not be null");
        Objects.requireNonNull(ao7, "ao7 must not be null");
        Objects.requireNonNull(ao8, "ao8 must not be null");
        return awaitAll(
            () -> Outcome.zipAccumulating(now(ao1), now(ao2), now(ao3), now(ao4),
                now(ao5), now(ao6), now(ao7), now(ao8)),
            Arrays.asList(ao1, ao2, ao3, ao4, ao5, ao6, ao7, ao8));
    }

    /**
     * Sequences a collection of {@code AsyncOutcome}s in parallel, accumulating all errors.
     *
     * <p>Unlike the fail-fast {@link #sequence}, this method collects <em>all</em> failures
     * into a {@link CompositeCause}. All inputs run concurrently via
     * {@code CompletableFuture.allOf}.
     *
     * @param asyncOutcomes the collection of {@code AsyncOutcome}s to sequence (must not be null, elements must not be null)
     * @param <T> the type of the success values
     * @return {@code Success(Seq<T>)} if all succeed, or {@code Failure(CompositeCause)} with all errors
     *
     * <pre>{@code
     * // All succeed — values collected in order
     * AsyncOutcome<Seq<String>> ok = AsyncOutcome.sequenceAccumulating(
     *     List.of(AsyncOutcome.success("a"), AsyncOutcome.success("b")));
     * // ok resolves to Success(List("a", "b"))
     *
     * // Multiple failures — all errors accumulated
     * AsyncOutcome<Seq<String>> failed = AsyncOutcome.sequenceAccumulating(
     *     List.of(
     *         AsyncOutcome.failure(Cause.of("err1")),
     *         AsyncOutcome.success("ok"),
     *         AsyncOutcome.failure(Cause.of("err2"))));
     * // failed resolves to Failure(CompositeCause["err1", "err2"])
     * }</pre>
     */
    public static <T> AsyncOutcome<Seq<T>> sequenceAccumulating(Iterable<? extends AsyncOutcome<? extends T>> asyncOutcomes) {
        ArrayList<AsyncOutcome<T>> inputs = copyOf(asyncOutcomes);
        return awaitAll(() -> Outcome.sequenceAccumulating(results(inputs)), inputs);
    }

    /**
     * Applies {@code mapper} to each element producing {@code AsyncOutcome}s, runs them in
     * parallel via {@code allOf}, then accumulates ALL errors (mapper exceptions + async Failures).
     *
     * <p>Unlike the fail-fast {@link #traverse}, this does <em>not</em> short-circuit on mapper
     * exceptions — all elements are mapped, and all errors (from both mapper exceptions and
     * async failures) are collected into a {@link CompositeCause}, in the order of the elements.
     *
     * @param elements the elements to traverse (must not be null)
     * @param mapper the function mapping each element to an {@code AsyncOutcome} (must not be null)
     * @param <A> the type of the input elements
     * @param <T> the type of the success values
     * @return {@code Success(Seq<T>)} if all succeed, or {@code Failure(CompositeCause)} with all errors
     *
     * <pre>{@code
     * // All succeed
     * AsyncOutcome<Seq<Integer>> lengths = AsyncOutcome.traverseAccumulating(
     *     List.of("a", "bb", "ccc"),
     *     s -> AsyncOutcome.success(s.length()));
     * // lengths resolves to Success(List(1, 2, 3))
     *
     * // Multiple failures — all errors accumulated
     * AsyncOutcome<Seq<String>> result = AsyncOutcome.traverseAccumulating(
     *     List.of("ok", "", "fine", ""),
     *     s -> s.isEmpty()
     *         ? AsyncOutcome.failure(Cause.of("empty string"))
     *         : AsyncOutcome.success(s));
     * // result resolves to Failure(CompositeCause["empty string", "empty string"])
     * }</pre>
     */
    public static <A, T> AsyncOutcome<Seq<T>> traverseAccumulating(
            Iterable<A> elements,
            Outcome.CheckedFunction<? super A, ? extends AsyncOutcome<? extends T>> mapper) {
        ArrayList<AsyncOutcome<T>> inputs = mapEach(elements, mapper, false);
        return awaitAll(() -> Outcome.sequenceAccumulating(results(inputs)), inputs);
    }

    // --- Race combinators ---

    /**
     * Returns the first {@code AsyncOutcome} that resolves to {@code Success}, racing all inputs.
     *
     * <p>All inputs are started concurrently (they are already running — this method only sets up
     * the race). As soon as any input resolves to {@code Success}, the result is completed with
     * that value. All other completions are ignored.
     *
     * <p>If <em>all</em> inputs fail, the result is completed with a {@code Failure} containing
     * all accumulated causes ({@link CompositeCause} if multiple, or a single {@link Cause} if only
     * one), in the order of the inputs.
     *
     * <p>The result always completes once the inputs do; a cancelled input counts as a failure.
     *
     * @param asyncOutcomes the inputs to race (must not be null or empty, elements must not be null)
     * @param <T> the type of the success value
     * @return {@code Success(value)} of the first success, or {@code Failure(accumulated causes)} if all fail
     * @throws IllegalArgumentException if {@code asyncOutcomes} is empty
     *
     * <pre>{@code
     * // First success in iteration order wins — failures are ignored
     * AsyncOutcome<String> winner = AsyncOutcome.firstSuccess(
     *     AsyncOutcome.failure(Cause.of("err1")),
     *     AsyncOutcome.success("a"),
     *     AsyncOutcome.success("b"));
     * // winner resolves to Success("a") — first success in iteration order
     *
     * // All fail — errors accumulated
     * AsyncOutcome<String> allFail = AsyncOutcome.firstSuccess(
     *     AsyncOutcome.failure(Cause.of("err1")),
     *     AsyncOutcome.failure(Cause.of("err2")));
     * // allFail resolves to Failure(CompositeCause["err1", "err2"])
     * }</pre>
     */
    @SafeVarargs
    public static <T> AsyncOutcome<T> firstSuccess(AsyncOutcome<? extends T>... asyncOutcomes) {
        return raceForSuccess(checkedInputs(asyncOutcomes));
    }

    /**
     * Returns the first {@code AsyncOutcome} of a collection that resolves to {@code Success}.
     *
     * <p>The same as {@link #firstSuccess(AsyncOutcome[])} for inputs held in a collection. If
     * <em>all</em> inputs fail, the result is a {@code Failure} with all their causes.
     *
     * @param asyncOutcomes the inputs to race (must not be null or empty, elements must not be null)
     * @param <T> the type of the success value
     * @return {@code Success(value)} of the first success, or {@code Failure(accumulated causes)} if all fail
     * @throws IllegalArgumentException if {@code asyncOutcomes} is empty
     * @throws NullPointerException if {@code asyncOutcomes} or one of its elements is null
     *
     * <pre>{@code
     * // One request per mirror, the first good answer wins
     * Executor executor = Executors.newFixedThreadPool(4);
     * List<AsyncOutcome<String>> requests = List.of("mirror1", "mirror2")
     *     .map(host -> AsyncOutcome.supply(() -> "page from " + host, executor));
     * AsyncOutcome<String> page = AsyncOutcome.firstSuccess(requests);
     * // page resolves to Success of whichever request succeeds first
     * }</pre>
     */
    public static <T> AsyncOutcome<T> firstSuccess(Iterable<? extends AsyncOutcome<? extends T>> asyncOutcomes) {
        ArrayList<AsyncOutcome<T>> inputs = copyOf(asyncOutcomes);
        if (inputs.isEmpty()) throw new IllegalArgumentException("asyncOutcomes must not be empty");
        return raceForSuccess(inputs);
    }

    /**
     * Returns the first {@code AsyncOutcome} to complete — regardless of success or failure.
     *
     * <p>All inputs run concurrently. Whichever resolves first (success <em>or</em> failure)
     * determines the result. All other completions are ignored.
     *
     * <p>Use this when you care about latency, not correctness of the outcome. For preferring
     * success over failure, use {@link #firstSuccess} instead.
     *
     * @param asyncOutcomes the inputs to race (must not be null or empty, elements must not be null)
     * @param <T> the type of the success value
     * @return the first {@code Outcome} to complete, success or failure
     * @throws IllegalArgumentException if {@code asyncOutcomes} is empty
     *
     * <pre>{@code
     * // First to complete in iteration order wins — regardless of success/failure
     * AsyncOutcome<String> first = AsyncOutcome.any(
     *     AsyncOutcome.failure(Cause.of("error")),
     *     AsyncOutcome.success("ok"));
     * // first resolves to Failure(Cause("error")) — first in iteration order
     *
     * // With pre-completed futures, iteration order determines the winner
     * AsyncOutcome<String> winner = AsyncOutcome.any(
     *     AsyncOutcome.success("a"),
     *     AsyncOutcome.success("b"));
     * // winner resolves to Success("a") — first in iteration order
     * }</pre>
     */
    @SafeVarargs
    public static <T> AsyncOutcome<T> any(AsyncOutcome<? extends T>... asyncOutcomes) {
        return firstOf(List.<AsyncOutcome<T>>ofAll(checkedInputs(asyncOutcomes)).map(input -> input.future).asJava());
    }

    // --- Manual completion ---

    /**
     * The producer side of an {@code AsyncOutcome} completed by hand, created by
     * {@link AsyncOutcome#promise()}.
     *
     * <p>The first completion wins: it returns {@code true}, every later one returns {@code false}
     * and changes nothing. All methods are safe to call from any thread. Operations without an
     * executor attached to {@link #outcome()} run on the thread that completes the promise.
     *
     * <pre>{@code
     * AsyncOutcome.Promise<String> promise = AsyncOutcome.promise();
     * boolean first = promise.succeed("hello");          // true
     * boolean second = promise.fail(Cause.of("late"));   // false
     * // promise.outcome() resolves to Success("hello")
     * }</pre>
     *
     * @param <T> the type of the success value
     */
    public static final class Promise<T> {

        private final AsyncOutcome<T> outcome = new AsyncOutcome<>(new CompletableFuture<>());

        private Promise() {
        }

        /**
         * Completes the outcome with {@code Success(value)}, unless it is already completed.
         *
         * @param value the success value (null is accepted, following Vavr convention)
         * @return {@code true} if this call completed the outcome, {@code false} if it was already completed
         *
         * <pre>{@code
         * AsyncOutcome.Promise<Integer> promise = AsyncOutcome.promise();
         * promise.succeed(42);
         * // promise.outcome() resolves to Success(42)
         * }</pre>
         */
        public boolean succeed(T value) {
            return outcome.future.complete(Outcome.success(value));
        }

        /**
         * Completes the outcome with {@code Failure(cause)}, unless it is already completed.
         *
         * @param cause the failure cause (must not be null)
         * @return {@code true} if this call completed the outcome, {@code false} if it was already completed
         * @throws NullPointerException if {@code cause} is null, also when already completed
         *
         * <pre>{@code
         * AsyncOutcome.Promise<Integer> promise = AsyncOutcome.promise();
         * promise.fail(Cause.of(new IOException("connection lost")));
         * // promise.outcome() resolves to Failure(Cause("connection lost"))
         * }</pre>
         */
        public boolean fail(Cause cause) {
            Objects.requireNonNull(cause, "cause must not be null");
            return outcome.future.complete(Outcome.failure(cause));
        }

        /**
         * Returns the {@code AsyncOutcome} that this promise completes, the same instance on every call.
         *
         * @return the consumer side of this promise
         *
         * <pre>{@code
         * AsyncOutcome.Promise<Integer> promise = AsyncOutcome.promise();
         * AsyncOutcome<Integer> doubled = promise.outcome().map(n -> n * 2);
         * promise.succeed(21);
         * // doubled resolves to Success(42)
         * }</pre>
         */
        public AsyncOutcome<T> outcome() {
            return outcome;
        }
    }

    // --- Internal helpers: capturing ---

    /**
     * Removes the wrappers that futures put around an exception. Never throws: a wrapper whose
     * {@code getCause()} throws is kept, and a cyclic or endless chain is returned as it came.
     */
    private static Throwable unwrap(Throwable throwable) {
        Throwable t = throwable;
        for (int i = 0; i < MAX_WRAPPERS; i++) {
            Throwable cause;
            try {
                cause = t instanceof CompletionException || t instanceof ExecutionException ? t.getCause() : null;
            } catch (Throwable broken) {
                return t;
            }
            if (cause == null) return t;
            t = cause;
        }
        return throwable;
    }

    /** {@link Cause#of(Throwable)} that survives a throwable whose own methods throw or return null. */
    private static Cause causeOf(Throwable throwable) {
        try {
            return Objects.requireNonNull(Cause.of(throwable));
        } catch (Throwable broken) {
            return Cause.of(throwable.getClass().getName(), throwable);
        }
    }

    /** The failure for a caught throwable, a fatal one included. */
    private static <T> Outcome<T> captured(Throwable throwable) {
        return Outcome.failure(causeOf(throwable));
    }

    /** Runs a computation that must end as an {@code Outcome}, whatever it throws. */
    private static <T> Outcome<T> capture(Outcome.CheckedSupplier<Outcome<T>> computation) {
        try {
            return computation.getChecked();
        } catch (Throwable t) {
            return captured(t);
        }
    }

    private static <T> Outcome<T> timedOut(Duration timeout) {
        return Outcome.failure(Cause.of("Timeout after " + timeout));
    }

    /** Nanoseconds of a non-negative duration; the maximum if they do not fit. */
    private static long toNanosClamped(Duration duration) {
        try {
            return duration.toNanos();
        } catch (ArithmeticException e) {
            return Long.MAX_VALUE;
        }
    }

    // --- Internal helpers: steps ---

    /** Starts a computation on the executor. */
    private static <T> AsyncOutcome<T> start(Outcome.CheckedSupplier<Outcome<T>> computation, Executor executor) {
        try {
            return new AsyncOutcome<>(CompletableFuture.supplyAsync(() -> capture(computation), executor));
        } catch (Throwable rejection) {
            return fromOutcome(captured(rejection));
        }
    }

    /**
     * Takes over a future from outside through a handler that must not throw.
     *
     * <p>A subclass of {@code CompletableFuture} creates every derived stage of its own class, whose
     * {@code cancel} may abort the source (the futures of {@code java.net.http.HttpClient} do), and
     * may override anything. Its stage is therefore relayed to a plain one.
     */
    private static <S, T> AsyncOutcome<T> handled(
            CompletableFuture<S> source, BiFunction<S, Throwable, Outcome<T>> handler) {
        if (source.getClass() == CompletableFuture.class) {
            return new AsyncOutcome<>(source.handle(handler));
        }
        return new AsyncOutcome<>(CompletableFuture.completedFuture(null)
            .thenCompose(ignored -> source.handle(handler))
            .exceptionally(thrown -> captured(unwrap(thrown))));
    }

    /** Appends a synchronous step, on the completing thread. */
    private <U> AsyncOutcome<U> then(Function<Outcome<T>, Outcome<U>> step) {
        return new AsyncOutcome<>(future.thenApply(outcome -> capture(() -> step.apply(outcome))));
    }

    /** Appends a synchronous step, on the executor. */
    private <U> AsyncOutcome<U> then(Function<Outcome<T>, Outcome<U>> step, Executor executor) {
        return normalised(future.thenApplyAsync(outcome -> capture(() -> step.apply(outcome)), executor));
    }

    /** Appends an asynchronous step that captures its own exceptions, on the completing thread. */
    private <U> AsyncOutcome<U> thenAsync(Function<Outcome<T>, CompletableFuture<Outcome<U>>> step) {
        return new AsyncOutcome<>(future.thenCompose(step));
    }

    /** Appends an asynchronous step that captures its own exceptions, on the executor. */
    private <U> AsyncOutcome<U> thenAsync(Function<Outcome<T>, CompletableFuture<Outcome<U>>> step, Executor executor) {
        return normalised(future.thenComposeAsync(step, executor));
    }

    /**
     * Turns the rejection that a stage bound to an executor may store into a failure. If this
     * source had failed, its cause is kept in front of the rejection.
     */
    private <U> AsyncOutcome<U> normalised(CompletableFuture<Outcome<U>> stage) {
        return new AsyncOutcome<>(stage.exceptionally(thrown -> {
            Cause rejection = causeOf(unwrap(thrown));
            return Outcome.failure(future.getNow(null) instanceof Outcome.Failure<T> failed
                ? Cause.all(failed.cause(), rejection)
                : rejection);
        }));
    }

    private static <T, U> CompletableFuture<Outcome<U>> onSuccess(
            Outcome<T> outcome, Outcome.CheckedFunction<T, CompletableFuture<Outcome<U>>> next) {
        if (outcome instanceof Outcome.Failure<T> failure) {
            return CompletableFuture.completedFuture(Outcome.failure(failure.cause()));
        }
        return composed(next, outcome.get());
    }

    private static <T> CompletableFuture<Outcome<T>> onFailure(
            Outcome<T> outcome, Outcome.CheckedFunction<Cause, CompletableFuture<Outcome<T>>> next) {
        if (outcome instanceof Outcome.Failure<T> failure) {
            return composed(next, failure.cause());
        }
        return CompletableFuture.completedFuture(outcome);
    }

    /** The future of what a user function returned. */
    private static <T> CompletableFuture<Outcome<T>> inner(AsyncOutcome<? extends T> returned, String nullMessage) {
        return AsyncOutcome.<T>narrow(Objects.requireNonNull(returned, nullMessage)).future;
    }

    private static <A, U> CompletableFuture<Outcome<U>> composed(
            Outcome.CheckedFunction<A, CompletableFuture<Outcome<U>>> next, A argument) {
        try {
            return next.applyChecked(argument);
        } catch (Throwable t) {
            return CompletableFuture.completedFuture(captured(t));
        }
    }

    /**
     * A side effect on the cause keeps the original cause also when it throws a fatal error, which
     * {@code Outcome} rethrows and which is captured here.
     */
    private static <T> Function<Outcome<T>, Outcome<T>> observing(Function<Outcome<T>, Outcome<T>> effect) {
        return outcome -> {
            try {
                return effect.apply(outcome);
            } catch (Throwable t) {
                return outcome instanceof Outcome.Failure<T> failure
                    ? Outcome.failure(Cause.all(failure.cause(), causeOf(t)))
                    : captured(t);
            }
        };
    }

    // --- Internal helpers: combinators ---

    private static <T> ArrayList<AsyncOutcome<T>> copyOf(Iterable<? extends AsyncOutcome<? extends T>> asyncOutcomes) {
        Objects.requireNonNull(asyncOutcomes, "asyncOutcomes must not be null");
        ArrayList<AsyncOutcome<T>> inputs = new ArrayList<>();
        for (AsyncOutcome<? extends T> ao : asyncOutcomes) {
            inputs.add(narrow(Objects.requireNonNull(ao, "asyncOutcomes must not contain null")));
        }
        return inputs;
    }

    private static <T> ArrayList<AsyncOutcome<T>> checkedInputs(AsyncOutcome<? extends T>[] asyncOutcomes) {
        Objects.requireNonNull(asyncOutcomes, "asyncOutcomes must not be null");
        if (asyncOutcomes.length == 0) throw new IllegalArgumentException("asyncOutcomes must not be empty");
        ArrayList<AsyncOutcome<T>> inputs = new ArrayList<>(asyncOutcomes.length);
        for (int i = 0; i < asyncOutcomes.length; i++) {
            inputs.add(narrow(Objects.requireNonNull(asyncOutcomes[i], "asyncOutcomes[" + i + "] must not be null")));
        }
        return inputs;
    }

    /**
     * Maps every element, keeping its place: a function that throws or returns null gives a failed
     * input, after which {@code stopAtError} leaves the remaining elements out.
     */
    private static <A, T> ArrayList<AsyncOutcome<T>> mapEach(
            Iterable<A> elements, Outcome.CheckedFunction<? super A, ? extends AsyncOutcome<? extends T>> mapper,
            boolean stopAtError) {
        Objects.requireNonNull(elements, "elements must not be null");
        Objects.requireNonNull(mapper, "mapper must not be null");
        ArrayList<AsyncOutcome<T>> inputs = new ArrayList<>();
        for (A a : elements) {
            try {
                inputs.add(narrow(Objects.requireNonNull(mapper.applyChecked(a), "mapper returned null AsyncOutcome")));
            } catch (Throwable t) {
                inputs.add(fromOutcome(captured(t)));
                if (stopAtError) break;
            }
        }
        return inputs;
    }

    /** The outcome of an input that has completed. */
    private static <T> Outcome<T> now(AsyncOutcome<? extends T> input) {
        return Outcome.narrow(input.join());
    }

    /** The outcomes of inputs that have all completed, in input order. */
    private static <T> Seq<Outcome<T>> results(Collection<AsyncOutcome<T>> inputs) {
        return List.ofAll(inputs).map(AsyncOutcome::join);
    }

    /**
     * Completes with the first failure of any input, or with {@code combine} once all succeeded.
     * {@code combine} may join the inputs, it runs only after all of them completed.
     */
    private static <R> AsyncOutcome<R> failFast(
            Outcome.CheckedSupplier<Outcome<R>> combine, Collection<? extends AsyncOutcome<?>> inputs) {
        return AsyncOutcome.<Object, R>race(
            outcome -> outcome instanceof Outcome.Failure<?> failed ? Outcome.failure(failed.cause()) : null,
            combine, inputs);
    }

    /** Completes with {@code combine} once all inputs completed, whatever their results are. */
    private static <R> AsyncOutcome<R> awaitAll(
            Outcome.CheckedSupplier<Outcome<R>> combine, Collection<? extends AsyncOutcome<?>> inputs) {
        CompletableFuture<?>[] futures = inputs.stream()
            .map((AsyncOutcome<?> input) -> input.future)
            .toArray(CompletableFuture<?>[]::new);
        return new AsyncOutcome<>(CompletableFuture.allOf(futures).thenApply(ignored -> capture(combine)));
    }

    /**
     * Completes with the first input that {@code decide} turns into a result (null means that it does
     * not decide), or with {@code combine} once all inputs completed. Of several inputs that have
     * completed already, the leftmost decides.
     */
    private static <T, R> AsyncOutcome<R> race(
            Function<Outcome<? extends T>, Outcome<R>> decide, Outcome.CheckedSupplier<Outcome<R>> combine,
            Collection<? extends AsyncOutcome<? extends T>> inputs) {
        ArrayList<AsyncOutcome<? extends T>> pending = new ArrayList<>();
        for (AsyncOutcome<? extends T> input : inputs) {
            Outcome<? extends T> known = input.future.getNow(null);
            Outcome<R> decided = known != null ? decide.apply(known) : null;
            if (decided != null) return fromOutcome(decided);
            if (known == null) pending.add(input);
        }
        ArrayList<CompletableFuture<Outcome<R>>> results = new ArrayList<>();
        for (AsyncOutcome<? extends T> input : pending) {
            results.add(input.future.thenCompose(outcome -> {
                Outcome<R> decided = decide.apply(outcome);
                return decided != null ? CompletableFuture.completedFuture(decided) : new CompletableFuture<>();
            }));
        }
        results.add(awaitAll(combine, inputs).future);
        return firstOf(results);
    }

    /**
     * The first of the futures to complete, the leftmost of those that have completed already.
     *
     * <p>Combinators are built only from JDK stages, which complete their dependents in a loop. A
     * callback that completes a result by itself recurses once per level: in a long chain the
     * stack overflow is lost in the callback's stage and the result never completes.
     */
    @SuppressWarnings("unchecked")
    private static <T> AsyncOutcome<T> firstOf(Collection<CompletableFuture<Outcome<T>>> futures) {
        CompletableFuture<?> first = CompletableFuture.anyOf(futures.toArray(CompletableFuture<?>[]::new));
        return new AsyncOutcome<>((CompletableFuture<Outcome<T>>) first);
    }

    private static <T> AsyncOutcome<T> raceForSuccess(Collection<AsyncOutcome<T>> inputs) {
        return AsyncOutcome.<T, T>race(
            outcome -> outcome.isSuccess() ? Outcome.narrow(outcome) : null,
            () -> {
                Seq<Outcome<T>> all = results(inputs);
                return all.find(Outcome::isSuccess)
                    .getOrElse(() -> Outcome.failure(Cause.all(all.map(outcome -> outcome.causeOption().get()))));
            },
            inputs);
    }
}
