package cz.gil.outcome;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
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
 * {@code CompletableFuture} <em>never completes exceptionally</em> for user-code errors — all
 * exceptions from user-supplied lambdas are captured as {@code Failure(Cause.of(throwable))}
 * (NFR10).
 *
 * <h2>Explicit Executor Model</h2>
 *
 * <p>{@code AsyncOutcome} does <em>not</em> use the default {@code ForkJoinPool.commonPool()}.
 * Every operation that requires an executor takes an explicit {@link java.util.concurrent.Executor}
 * parameter. This makes thread-pool usage visible and predictable — no hidden parallelism.
 *
 * <h2>Relationship to {@code Outcome}</h2>
 *
 * <ul>
 *   <li>{@code Outcome<T>} — synchronous, immediately available result</li>
 *   <li>{@code AsyncOutcome<T>} — asynchronous, wraps a {@code CompletableFuture<Outcome<T>>}</li>
 *   <li>Use {@link #join()} or {@link #join(java.time.Duration)} to block and unwrap to {@code Outcome<T>}</li>
 *   <li>Use {@link #toCompletableFuture()} for lossless access to the underlying future</li>
 *   <li>Use {@link #toCompletionStage()} for interop with APIs expecting {@code CompletionStage<T>}</li>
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
 *   <li>{@link #supply(java.util.function.Supplier, java.util.concurrent.Executor)} — runs a supplier on an executor</li>
 *   <li>{@link #supplyOutcome(java.util.function.Supplier, java.util.concurrent.Executor)} — runs a supplier returning {@code Outcome} on an executor</li>
 * </ul>
 *
 * <p>Transformations:
 * <ul>
 *   <li>{@link #map(Outcome.CheckedFunction)} — transforms the success value</li>
 *   <li>{@link #mapAsync(Outcome.CheckedFunction)} — transforms the success value via a CF-returning function</li>
 *   <li>{@link #flatMap(Outcome.CheckedFunction)} — chains with an Outcome-returning function</li>
 *   <li>{@link #flatMapAsync(Outcome.CheckedFunction)} — chains with an AsyncOutcome-returning function</li>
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
 *   <li>{@link #recoverWith(Outcome.CheckedFunction)} — maps failure cause to a new AsyncOutcome</li>
 *   <li>{@link #orElse(Outcome.CheckedSupplier)} — provides an alternative AsyncOutcome on failure</li>
 * </ul>
 *
 * <p>Terminal / blocking:
 * <ul>
 *   <li>{@link #fold(Outcome.CheckedFunction, Outcome.CheckedFunction)} — catamorphism, maps both branches</li>
 *   <li>{@link #join()} — blocks until completion, returns {@code Outcome<T>}</li>
 *   <li>{@link #join(java.time.Duration)} — blocks with timeout, returns {@code Outcome<T>}</li>
 * </ul>
 *
 * <p>Conversions:
 * <ul>
 *   <li>{@link #toCompletableFuture()} — lossless, returns {@code CompletableFuture<Outcome<T>>}</li>
 *   <li>{@link #toCompletionStage()} — lossy, returns {@code CompletionStage<T>} (failure → {@link CauseException})</li>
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
 *   <li>{@link #firstSuccess(AsyncOutcome[])} — races inputs, returns first success</li>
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

    private static final Logger logger = LoggerFactory.getLogger(AsyncOutcome.class);

    private final CompletableFuture<Outcome<T>> future;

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
     * exceptionally — the CF invariant (NFR10) is preserved.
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
    public static <T> AsyncOutcome<T> of(CompletableFuture<T> cf) {
        Objects.requireNonNull(cf, "cf must not be null");
        CompletableFuture<Outcome<T>> wrapped = cf.handle((value, throwable) -> {
            if (throwable != null) {
                Cause cause = Cause.of(throwable);
                if (logger.isTraceEnabled()) {
                    logger.trace("operation=of stage=failure_capture cause_type={} message={}",
                        throwable.getClass().getSimpleName(), cause.message());
                }
                return Outcome.failure(cause);
            }
            return Outcome.success(value);
        });
        return new AsyncOutcome<>(wrapped);
    }

    /**
     * Wraps a {@code CompletableFuture<T>} with a custom error mapper.
     *
     * <p>Normal completion maps to {@code Success(value)}; exceptional completion is passed to
     * {@code errorMapper} to produce a custom {@link Cause}. If the error mapper itself throws,
     * the exception is captured as {@code Failure(Cause.of(throwable))}. The resulting internal
     * CF never completes exceptionally.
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
    public static <T> AsyncOutcome<T> of(CompletableFuture<T> cf, Function<Throwable, Cause> errorMapper) {
        Objects.requireNonNull(cf, "cf must not be null");
        Objects.requireNonNull(errorMapper, "errorMapper must not be null");
        CompletableFuture<Outcome<T>> wrapped = cf.handle((value, throwable) -> {
            if (throwable != null) {
                try {
                    return Outcome.failure(errorMapper.apply(throwable));
                } catch (Throwable t) {
                    Cause cause = Cause.of(t);
                    if (logger.isTraceEnabled()) {
                        logger.trace("operation=of stage=failure_capture cause_type={} message={}",
                            t.getClass().getSimpleName(), cause.message());
                    }
                    return Outcome.failure(cause);
                }
            }
            return Outcome.success(value);
        });
        return new AsyncOutcome<>(wrapped);
    }

    /**
     * Runs {@code supplier} on the given {@code executor}, wrapping the result.
     *
     * <p>The supplier is executed asynchronously on the provided executor. A normal return value
     * is wrapped as {@code Success(value)}; any thrown {@code Throwable} is captured as
     * {@code Failure(Cause.of(throwable))}. Unlike {@code CompletableFuture.supplyAsync()},
     * the executor is always explicit — no hidden {@code ForkJoinPool} usage.
     *
     * @param supplier the supplier to execute (must not be null)
     * @param executor the executor to run the supplier on (must not be null)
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
     * }</pre>
     */
    public static <T> AsyncOutcome<T> supply(Supplier<T> supplier, Executor executor) {
        Objects.requireNonNull(supplier, "supplier must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        if (logger.isTraceEnabled()) {
            logger.trace("operation=supply stage=executor_handoff executor={}",
                executor.getClass().getSimpleName());
        }
        CompletableFuture<Outcome<T>> cf = CompletableFuture.supplyAsync(
            () -> {
                try {
                    return Outcome.success(supplier.get());
                } catch (Throwable t) {
                    Cause cause = Cause.of(t);
                    if (logger.isTraceEnabled()) {
                        logger.trace("operation=supply stage=failure_capture cause_type={} message={}",
                            t.getClass().getSimpleName(), cause.message());
                    }
                    return Outcome.failure(cause);
                }
            },
            executor
        );
        return new AsyncOutcome<>(cf);
    }

    /**
     * Runs a supplier returning {@code Outcome<T>} on the given {@code executor}.
     *
     * <p>The supplier is executed asynchronously on the provided executor. The returned
     * {@code Outcome} is preserved unchanged — if the supplier returns a {@code Failure},
     * it remains a {@code Failure}. Any thrown {@code Throwable} is captured as
     * {@code Failure(Cause.of(throwable))}.
     *
     * <p>This is useful when a blocking call already returns {@code Outcome<T>} and you want
     * to run it asynchronously without double-wrapping.
     *
     * @param supplier the supplier returning an {@code Outcome} (must not be null)
     * @param executor the executor to run the supplier on (must not be null)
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
    public static <T> AsyncOutcome<T> supplyOutcome(Supplier<Outcome<T>> supplier, Executor executor) {
        Objects.requireNonNull(supplier, "supplier must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        if (logger.isTraceEnabled()) {
            logger.trace("operation=supplyOutcome stage=executor_handoff executor={}",
                executor.getClass().getSimpleName());
        }
        CompletableFuture<Outcome<T>> cf = CompletableFuture.supplyAsync(
            () -> {
                try {
                    return supplier.get();
                } catch (Throwable t) {
                    Cause cause = Cause.of(t);
                    if (logger.isTraceEnabled()) {
                        logger.trace("operation=supplyOutcome stage=failure_capture cause_type={} message={}",
                            t.getClass().getSimpleName(), cause.message());
                    }
                    return Outcome.failure(cause);
                }
            },
            executor
        );
        return new AsyncOutcome<>(cf);
    }

    // --- Core operations ---

    /**
     * Applies {@code mapper} to the value if this is a {@code Success}, returning a new
     * {@code AsyncOutcome<U>}.
     *
     * <p>Short-circuits on {@code Failure} — the mapper is not invoked and the original cause
     * is propagated. Exceptions thrown by the mapper are captured as
     * {@code Failure(Cause.of(throwable))} (NFR10).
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
        return new AsyncOutcome<>(future.thenApply(outcome -> {
            try {
                Outcome<U> result = outcome.map(mapper);
                // Outcome.Success.map() catches mapper exceptions internally and returns Failure.
                // Detect this case and log failure_capture for the captured exception.
                if (outcome.isSuccess() && result.isFailure() && logger.isTraceEnabled()) {
                    Cause cause = ((Outcome.Failure<U>) result).cause();
                    if (cause instanceof Cause.ExceptionalCause ec) {
                        logger.trace("operation=map stage=failure_capture cause_type={} message={}",
                            ec.throwable().getClass().getSimpleName(), cause.message());
                    }
                }
                return result;
            } catch (Throwable t) {
                Cause cause = Cause.of(t);
                if (logger.isTraceEnabled()) {
                    logger.trace("operation=map stage=failure_capture cause_type={} message={}",
                        t.getClass().getSimpleName(), cause.message());
                }
                return Outcome.failure(cause);
            }
        }));
    }

    /**
     * Applies {@code mapper} to the value on the given {@code executor} if this is a {@code Success}.
     *
     * <p>The mapper runs on the specified executor, not the thread that completed the previous
     * stage. Short-circuits on {@code Failure}. Exceptions captured as
     * {@code Failure(Cause.of(throwable))} (NFR10).
     *
     * @param mapper the function to apply to the success value (must not be null)
     * @param executor the executor to run the mapper on (must not be null)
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
     * // Failure path — mapper not invoked, executor not used
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("error"));
     * AsyncOutcome<Integer> result = failed.map(String::length, executor);
     * // result resolves to Failure(Cause("error"))
     * }</pre>
     */
    public <U> AsyncOutcome<U> map(Outcome.CheckedFunction<? super T, ? extends U> mapper, Executor executor) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        if (logger.isTraceEnabled()) {
            logger.trace("operation=map stage=executor_handoff executor={}",
                executor.getClass().getSimpleName());
        }
        return new AsyncOutcome<>(future.thenApplyAsync(outcome -> {
            try {
                return outcome.map(mapper);
            } catch (Throwable t) {
                Cause cause = Cause.of(t);
                if (logger.isTraceEnabled()) {
                    logger.trace("operation=map stage=failure_capture cause_type={} message={}",
                        t.getClass().getSimpleName(), cause.message());
                }
                return Outcome.failure(cause);
            }
        }, executor));
    }

    /**
     * Applies {@code mapper} (returning a raw {@code CompletableFuture<U>}) to the value if this
     * is a {@code Success}, wrapping the result to preserve the CF invariant.
     *
     * <p>Short-circuits on {@code Failure}. The raw CF returned by the mapper is wrapped via
     * {@link AsyncOutcome#of(CompletableFuture)} — exceptional completion of the CF is captured
     * as {@code Failure(Cause.of(throwable))} (NFR10).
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
    public <U> AsyncOutcome<U> mapAsync(Outcome.CheckedFunction<? super T, ? extends CompletableFuture<U>> mapper) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        CompletableFuture<Outcome<U>> result = future.thenCompose(outcome -> {
            if (outcome.isSuccess()) {
                try {
                    CompletableFuture<U> cf = mapper.apply(outcome.get());
                    Objects.requireNonNull(cf, "mapper returned null CompletableFuture");
                    return AsyncOutcome.of(cf).toCompletableFuture();
                } catch (Throwable t) {
                    Cause cause = Cause.of(t);
                    if (logger.isTraceEnabled()) {
                        logger.trace("operation=mapAsync stage=failure_capture cause_type={} message={}",
                            t.getClass().getSimpleName(), cause.message());
                    }
                    return CompletableFuture.completedFuture(Outcome.failure(cause));
                }
            }
            Cause cause = ((Outcome.Failure<T>) outcome).cause();
            return CompletableFuture.completedFuture(Outcome.failure(cause));
        });
        return new AsyncOutcome<>(result);
    }

    /**
     * Applies {@code mapper} (returning a raw {@code CompletableFuture<U>}) on the given
     * {@code executor} if this is a {@code Success}.
     *
     * <p>The mapper is invoked on the specified executor. Short-circuits on {@code Failure}.
     * The raw CF returned by the mapper is wrapped via {@link AsyncOutcome#of(CompletableFuture)}
     * to preserve the CF invariant (NFR10).
     *
     * @param mapper the function returning a {@code CompletableFuture<U>} (must not be null)
     * @param executor the executor to run the mapper on (must not be null)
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
    public <U> AsyncOutcome<U> mapAsync(Outcome.CheckedFunction<? super T, ? extends CompletableFuture<U>> mapper, Executor executor) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        if (logger.isTraceEnabled()) {
            logger.trace("operation=mapAsync stage=executor_handoff executor={}",
                executor.getClass().getSimpleName());
        }
        CompletableFuture<Outcome<U>> result = future.thenComposeAsync(outcome -> {
            if (outcome.isSuccess()) {
                try {
                    CompletableFuture<U> cf = mapper.apply(outcome.get());
                    Objects.requireNonNull(cf, "mapper returned null CompletableFuture");
                    return AsyncOutcome.of(cf).toCompletableFuture();
                } catch (Throwable t) {
                    Cause cause = Cause.of(t);
                    if (logger.isTraceEnabled()) {
                        logger.trace("operation=mapAsync stage=failure_capture cause_type={} message={}",
                            t.getClass().getSimpleName(), cause.message());
                    }
                    return CompletableFuture.completedFuture(Outcome.failure(cause));
                }
            }
            Cause cause = ((Outcome.Failure<T>) outcome).cause();
            return CompletableFuture.completedFuture(Outcome.failure(cause));
        }, executor);
        return new AsyncOutcome<>(result);
    }

    /**
     * Applies {@code mapper} (returning {@code Outcome<U>}) to the value if this is a
     * {@code Success}, flattening the result.
     *
     * <p>Short-circuits on {@code Failure} — the mapper is not invoked. Delegates to
     * {@link Outcome#flatMap}. Exceptions captured as {@code Failure(Cause.of(throwable))}
     * (NFR10).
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
        return new AsyncOutcome<>(future.thenApply(outcome -> {
            try {
                return outcome.flatMap(mapper);
            } catch (Throwable t) {
                Cause cause = Cause.of(t);
                if (logger.isTraceEnabled()) {
                    logger.trace("operation=flatMap stage=failure_capture cause_type={} message={}",
                        t.getClass().getSimpleName(), cause.message());
                }
                return Outcome.failure(cause);
            }
        }));
    }

    /**
     * Applies {@code mapper} (returning {@code Outcome<U>}) on the given {@code executor} if this
     * is a {@code Success}, flattening the result.
     *
     * <p>The mapper is invoked on the specified executor. Short-circuits on {@code Failure}.
     * Exceptions captured as {@code Failure(Cause.of(throwable))} (NFR10).
     *
     * @param mapper the function returning an {@code Outcome<U>} (must not be null)
     * @param executor the executor to run the mapper on (must not be null)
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
        if (logger.isTraceEnabled()) {
            logger.trace("operation=flatMap stage=executor_handoff executor={}",
                executor.getClass().getSimpleName());
        }
        return new AsyncOutcome<>(future.thenApplyAsync(outcome -> {
            try {
                return outcome.flatMap(mapper);
            } catch (Throwable t) {
                Cause cause = Cause.of(t);
                if (logger.isTraceEnabled()) {
                    logger.trace("operation=flatMap stage=failure_capture cause_type={} message={}",
                        t.getClass().getSimpleName(), cause.message());
                }
                return Outcome.failure(cause);
            }
        }, executor));
    }

    /**
     * Applies {@code mapper} (returning {@code AsyncOutcome<U>}) to the value if this is a
     * {@code Success}, flattening the result.
     *
     * <p>Short-circuits on {@code Failure}. This is the primary chaining operation when the
     * transformation itself is asynchronous. Exceptions captured as
     * {@code Failure(Cause.of(throwable))} (NFR10).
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
    public <U> AsyncOutcome<U> flatMapAsync(Outcome.CheckedFunction<? super T, ? extends AsyncOutcome<U>> mapper) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        CompletableFuture<Outcome<U>> result = future.thenCompose(outcome -> {
            if (outcome.isSuccess()) {
                try {
                    AsyncOutcome<U> next = mapper.apply(outcome.get());
                    Objects.requireNonNull(next, "mapper returned null AsyncOutcome");
                    return next.toCompletableFuture();
                } catch (Throwable t) {
                    Cause cause = Cause.of(t);
                    if (logger.isTraceEnabled()) {
                        logger.trace("operation=flatMapAsync stage=failure_capture cause_type={} message={}",
                            t.getClass().getSimpleName(), cause.message());
                    }
                    return CompletableFuture.completedFuture(Outcome.failure(cause));
                }
            }
            Cause cause = ((Outcome.Failure<T>) outcome).cause();
            return CompletableFuture.completedFuture(Outcome.failure(cause));
        });
        return new AsyncOutcome<>(result);
    }

    /**
     * Applies {@code mapper} (returning {@code AsyncOutcome<U>}) on the given {@code executor} if
     * this is a {@code Success}, flattening the result.
     *
     * <p>The mapper is invoked on the specified executor. Short-circuits on {@code Failure}.
     * Exceptions captured as {@code Failure(Cause.of(throwable))} (NFR10).
     *
     * @param mapper the function returning an {@code AsyncOutcome<U>} (must not be null)
     * @param executor the executor to run the mapper on (must not be null)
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
    public <U> AsyncOutcome<U> flatMapAsync(Outcome.CheckedFunction<? super T, ? extends AsyncOutcome<U>> mapper, Executor executor) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        if (logger.isTraceEnabled()) {
            logger.trace("operation=flatMapAsync stage=executor_handoff executor={}",
                executor.getClass().getSimpleName());
        }
        CompletableFuture<Outcome<U>> result = future.thenComposeAsync(outcome -> {
            if (outcome.isSuccess()) {
                try {
                    AsyncOutcome<U> next = mapper.apply(outcome.get());
                    Objects.requireNonNull(next, "mapper returned null AsyncOutcome");
                    return next.toCompletableFuture();
                } catch (Throwable t) {
                    Cause cause = Cause.of(t);
                    if (logger.isTraceEnabled()) {
                        logger.trace("operation=flatMapAsync stage=failure_capture cause_type={} message={}",
                            t.getClass().getSimpleName(), cause.message());
                    }
                    return CompletableFuture.completedFuture(Outcome.failure(cause));
                }
            }
            Cause cause = ((Outcome.Failure<T>) outcome).cause();
            return CompletableFuture.completedFuture(Outcome.failure(cause));
        }, executor);
        return new AsyncOutcome<>(result);
    }

    /**
     * Returns a new {@code AsyncOutcome<T>} that resolves to {@code Failure(timeoutCause)} if the
     * underlying computation does not complete within {@code duration}.
     *
     * <p>The original computation is <em>not</em> cancelled (FR25) — only the returned copy
     * times out. If the computation completes before the deadline, the result is preserved.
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
        CompletableFuture<Outcome<T>> timedCopy = future.copy()
            .completeOnTimeout(Outcome.failure(timeoutCause), duration.toMillis(), TimeUnit.MILLISECONDS);
        return new AsyncOutcome<>(timedCopy);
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
        return new AsyncOutcome<>(future.thenApply(outcome -> {
            try {
                return outcome.peek(action);
            } catch (Throwable t) {
                Cause cause = Cause.of(t);
                if (logger.isTraceEnabled()) {
                    logger.trace("operation=peek stage=failure_capture cause_type={} message={}",
                        t.getClass().getSimpleName(), cause.message());
                }
                return Outcome.failure(cause);
            }
        }));
    }

    /**
     * Executes {@code action} with the success value on the given {@code executor} if this is a
     * {@code Success}.
     *
     * <p>The action runs on the specified executor. Short-circuits on {@code Failure}. The
     * resolved {@code Outcome} is preserved unless the action throws.
     *
     * @param action the action to execute on the success value (must not be null)
     * @param executor the executor to run the action on (must not be null)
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
     * // Failure path — action not invoked, executor not used
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("error"));
     * AsyncOutcome<String> result = failed.peek(
     *     value -> System.out.println("Got: " + value), executor);
     * // result resolves to Failure(Cause("error"))
     * }</pre>
     */
    public AsyncOutcome<T> peek(Outcome.CheckedConsumer<? super T> action, Executor executor) {
        Objects.requireNonNull(action, "action must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        if (logger.isTraceEnabled()) {
            logger.trace("operation=peek stage=executor_handoff executor={}",
                executor.getClass().getSimpleName());
        }
        return new AsyncOutcome<>(future.thenApplyAsync(outcome -> {
            try {
                return outcome.peek(action);
            } catch (Throwable t) {
                Cause cause = Cause.of(t);
                if (logger.isTraceEnabled()) {
                    logger.trace("operation=peek stage=failure_capture cause_type={} message={}",
                        t.getClass().getSimpleName(), cause.message());
                }
                return Outcome.failure(cause);
            }
        }, executor));
    }

    /**
     * Executes {@code action} with the failure cause if this is a {@code Failure}.
     *
     * <p>Short-circuits on {@code Success} — the action is not invoked. The resolved
     * {@code Outcome} is preserved unless the action throws, in which case the result is
     * {@code Failure(Cause.of(throwable))}.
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
        return new AsyncOutcome<>(future.thenApply(outcome -> {
            try {
                return outcome.peekCause(action);
            } catch (Throwable t) {
                Cause cause = Cause.of(t);
                if (logger.isTraceEnabled()) {
                    logger.trace("operation=peekCause stage=failure_capture cause_type={} message={}",
                        t.getClass().getSimpleName(), cause.message());
                }
                return Outcome.failure(cause);
            }
        }));
    }

    /**
     * Executes {@code action} with the failure cause on the given {@code executor} if this is a
     * {@code Failure}.
     *
     * <p>The action runs on the specified executor. Short-circuits on {@code Success}. The
     * resolved {@code Outcome} is preserved unless the action throws.
     *
     * @param action the action to execute on the failure cause (must not be null)
     * @param executor the executor to run the action on (must not be null)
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
        if (logger.isTraceEnabled()) {
            logger.trace("operation=peekCause stage=executor_handoff executor={}",
                executor.getClass().getSimpleName());
        }
        return new AsyncOutcome<>(future.thenApplyAsync(outcome -> {
            try {
                return outcome.peekCause(action);
            } catch (Throwable t) {
                Cause cause = Cause.of(t);
                if (logger.isTraceEnabled()) {
                    logger.trace("operation=peekCause stage=failure_capture cause_type={} message={}",
                        t.getClass().getSimpleName(), cause.message());
                }
                return Outcome.failure(cause);
            }
        }, executor));
    }

    /**
     * Executes the matching action — {@code successAction} on {@code Success}, {@code failureAction}
     * on {@code Failure}.
     *
     * <p>Exactly one of the two actions is invoked, depending on the outcome state. The resolved
     * {@code Outcome} is preserved unless the action throws, in which case the result is
     * {@code Failure(Cause.of(throwable))}.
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
        return new AsyncOutcome<>(future.thenApply(outcome -> {
            try {
                return outcome.tap(successAction, failureAction);
            } catch (Throwable t) {
                Cause cause = Cause.of(t);
                if (logger.isTraceEnabled()) {
                    logger.trace("operation=tap stage=failure_capture cause_type={} message={}",
                        t.getClass().getSimpleName(), cause.message());
                }
                return Outcome.failure(cause);
            }
        }));
    }

    /**
     * Executes the matching action on the given {@code executor}.
     *
     * <p>The selected action runs on the specified executor. The resolved {@code Outcome} is
     * preserved unless the action throws.
     *
     * @param successAction the action to execute on the success value (must not be null)
     * @param failureAction the action to execute on the failure cause (must not be null)
     * @param executor the executor to run the action on (must not be null)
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
        if (logger.isTraceEnabled()) {
            logger.trace("operation=tap stage=executor_handoff executor={}",
                executor.getClass().getSimpleName());
        }
        return new AsyncOutcome<>(future.thenApplyAsync(outcome -> {
            try {
                return outcome.tap(successAction, failureAction);
            } catch (Throwable t) {
                Cause cause = Cause.of(t);
                if (logger.isTraceEnabled()) {
                    logger.trace("operation=tap stage=failure_capture cause_type={} message={}",
                        t.getClass().getSimpleName(), cause.message());
                }
                return Outcome.failure(cause);
            }
        }, executor));
    }

    // --- Recovery ---

    /**
     * Applies {@code mapper} to the failure cause if this is a {@code Failure}, wrapping the
     * result as {@code Success}.
     *
     * <p>Short-circuits on {@code Success} — the mapper is not invoked. The mapper returns a
     * plain value {@code T}, which is automatically wrapped in {@code Success}. If you need to
     * control whether the recovery produces a {@code Success} or {@code Failure}, use
     * {@link #recoverWith} instead. Exceptions are captured as {@code Failure(Cause.of(throwable))}.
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
        return new AsyncOutcome<>(future.thenApply(outcome -> {
            if (outcome.isFailure()) {
                Cause originalCause = ((Outcome.Failure<T>) outcome).cause();
                Outcome<T> result;
                try {
                    result = outcome.recover(mapper);
                } catch (Throwable t) {
                    Cause cause = Cause.of(t);
                    if (logger.isTraceEnabled()) {
                        logger.trace("operation=recover stage=failure_capture cause_type={} message={}",
                            t.getClass().getSimpleName(), cause.message());
                        logger.trace("operation=recover stage=recovery_attempt cause_type={} recovered=false",
                            originalCause.getClass().getSimpleName());
                    }
                    return Outcome.failure(cause);
                }
                if (logger.isTraceEnabled()) {
                    logger.trace("operation=recover stage=recovery_attempt cause_type={} recovered={}",
                        originalCause.getClass().getSimpleName(), result.isSuccess());
                }
                return result;
            }
            return outcome;
        }));
    }

    /**
     * Applies {@code mapper} to the failure cause on the given {@code executor} if this is a
     * {@code Failure}, wrapping the result as {@code Success}.
     *
     * <p>The mapper runs on the specified executor. Short-circuits on {@code Success}.
     * Exceptions captured as {@code Failure(Cause.of(throwable))}.
     *
     * @param mapper the function to apply to the failure cause (must not be null)
     * @param executor the executor to run the mapper on (must not be null)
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
        if (logger.isTraceEnabled()) {
            logger.trace("operation=recover stage=executor_handoff executor={}",
                executor.getClass().getSimpleName());
        }
        return new AsyncOutcome<>(future.thenApplyAsync(outcome -> {
            if (outcome.isFailure()) {
                Cause originalCause = ((Outcome.Failure<T>) outcome).cause();
                Outcome<T> result;
                try {
                    result = outcome.recover(mapper);
                } catch (Throwable t) {
                    Cause cause = Cause.of(t);
                    if (logger.isTraceEnabled()) {
                        logger.trace("operation=recover stage=failure_capture cause_type={} message={}",
                            t.getClass().getSimpleName(), cause.message());
                        logger.trace("operation=recover stage=recovery_attempt cause_type={} recovered=false",
                            originalCause.getClass().getSimpleName());
                    }
                    return Outcome.failure(cause);
                }
                if (logger.isTraceEnabled()) {
                    logger.trace("operation=recover stage=recovery_attempt cause_type={} recovered={}",
                        originalCause.getClass().getSimpleName(), result.isSuccess());
                }
                return result;
            }
            return outcome;
        }, executor));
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
     * @param mapper the function returning an {@code AsyncOutcome<T>} for recovery (must not be null)
     * @return a new {@code AsyncOutcome<T>} with the recovery result, or the original success
     * @throws NullPointerException if {@code mapper} is null
     *
     * <pre>{@code
     * // Failure path — async recovery
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("primary failed"));
     * AsyncOutcome<String> recovered = failed.recoverWith(
     *     cause -> AsyncOutcome.success("fallback value"));
     * // recovered resolves to Success("fallback value")
     *
     * // Success path — mapper not invoked
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<String> result = ao.recoverWith(
     *     cause -> AsyncOutcome.success("fallback"));
     * // result resolves to Success("hello")
     *
     * // Conditional recovery — mapper can return Failure
     * AsyncOutcome<String> failed2 = AsyncOutcome.failure(Cause.of("fatal"));
     * AsyncOutcome<String> conditional = failed2.recoverWith(cause -> {
     *     if (cause.message().contains("fatal")) {
     *         return AsyncOutcome.failure(cause); // not recoverable
     *     }
     *     return AsyncOutcome.success("recovered");
     * });
     * // conditional resolves to Failure(Cause("fatal"))
     * }</pre>
     */
    public AsyncOutcome<T> recoverWith(Outcome.CheckedFunction<? super Cause, ? extends AsyncOutcome<T>> mapper) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        CompletableFuture<Outcome<T>> result = future.thenCompose(outcome -> {
            if (outcome.isFailure()) {
                Cause originalCause = ((Outcome.Failure<T>) outcome).cause();
                try {
                    AsyncOutcome<T> recovery = mapper.apply(originalCause);
                    Objects.requireNonNull(recovery, "mapper returned null AsyncOutcome");
                    if (logger.isTraceEnabled()) {
                        logger.trace("operation=recoverWith stage=recovery_attempt cause_type={} recovered=true",
                            originalCause.getClass().getSimpleName());
                    }
                    return recovery.toCompletableFuture();
                } catch (Throwable t) {
                    Cause cause = Cause.of(t);
                    if (logger.isTraceEnabled()) {
                        logger.trace("operation=recoverWith stage=failure_capture cause_type={} message={}",
                            t.getClass().getSimpleName(), cause.message());
                        logger.trace("operation=recoverWith stage=recovery_attempt cause_type={} recovered=false",
                            originalCause.getClass().getSimpleName());
                    }
                    return CompletableFuture.completedFuture(Outcome.failure(cause));
                }
            }
            return CompletableFuture.completedFuture(outcome);
        });
        return new AsyncOutcome<>(result);
    }

    /**
     * Applies {@code mapper} (returning {@code AsyncOutcome<T>}) on the given {@code executor} if
     * this is a {@code Failure}, flattening the result.
     *
     * <p>The mapper is invoked on the specified executor. Short-circuits on {@code Success}.
     * Exceptions captured as {@code Failure(Cause.of(throwable))}.
     *
     * @param mapper the function returning an {@code AsyncOutcome<T>} for recovery (must not be null)
     * @param executor the executor to run the mapper on (must not be null)
     * @return a new {@code AsyncOutcome<T>} with the recovery result, or the original success
     * @throws NullPointerException if {@code mapper} or {@code executor} is null
     *
     * <pre>{@code
     * Executor executor = Executors.newSingleThreadExecutor();
     *
     * // Failure path — async recovery on executor
     * AsyncOutcome<String> failed = AsyncOutcome.failure(Cause.of("primary failed"));
     * AsyncOutcome<String> recovered = failed.recoverWith(
     *     cause -> AsyncOutcome.success("fallback value"), executor);
     * // recovered resolves to Success("fallback value")
     *
     * // Success path — mapper not invoked
     * AsyncOutcome<String> ao = AsyncOutcome.success("hello");
     * AsyncOutcome<String> result = ao.recoverWith(
     *     cause -> AsyncOutcome.success("fallback"), executor);
     * // result resolves to Success("hello")
     * }</pre>
     */
    public AsyncOutcome<T> recoverWith(Outcome.CheckedFunction<? super Cause, ? extends AsyncOutcome<T>> mapper, Executor executor) {
        Objects.requireNonNull(mapper, "mapper must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        if (logger.isTraceEnabled()) {
            logger.trace("operation=recoverWith stage=executor_handoff executor={}",
                executor.getClass().getSimpleName());
        }
        CompletableFuture<Outcome<T>> result = future.thenComposeAsync(outcome -> {
            if (outcome.isFailure()) {
                Cause originalCause = ((Outcome.Failure<T>) outcome).cause();
                try {
                    AsyncOutcome<T> recovery = mapper.apply(originalCause);
                    Objects.requireNonNull(recovery, "mapper returned null AsyncOutcome");
                    if (logger.isTraceEnabled()) {
                        logger.trace("operation=recoverWith stage=recovery_attempt cause_type={} recovered=true",
                            originalCause.getClass().getSimpleName());
                    }
                    return recovery.toCompletableFuture();
                } catch (Throwable t) {
                    Cause cause = Cause.of(t);
                    if (logger.isTraceEnabled()) {
                        logger.trace("operation=recoverWith stage=failure_capture cause_type={} message={}",
                            t.getClass().getSimpleName(), cause.message());
                        logger.trace("operation=recoverWith stage=recovery_attempt cause_type={} recovered=false",
                            originalCause.getClass().getSimpleName());
                    }
                    return CompletableFuture.completedFuture(Outcome.failure(cause));
                }
            }
            return CompletableFuture.completedFuture(outcome);
        }, executor);
        return new AsyncOutcome<>(result);
    }

    /**
     * Invokes {@code supplier} to produce a fallback {@code AsyncOutcome<T>} if this is a
     * {@code Failure}.
     *
     * <p>Short-circuits on {@code Success} — the supplier is not invoked. Unlike
     * {@link #recoverWith}, the supplier does not receive the failure cause — use this when the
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
    public AsyncOutcome<T> orElse(Outcome.CheckedSupplier<? extends AsyncOutcome<T>> supplier) {
        Objects.requireNonNull(supplier, "supplier must not be null");
        CompletableFuture<Outcome<T>> result = future.thenCompose(outcome -> {
            if (outcome.isFailure()) {
                try {
                    AsyncOutcome<T> fallback = supplier.get();
                    Objects.requireNonNull(fallback, "supplier returned null AsyncOutcome");
                    return fallback.toCompletableFuture();
                } catch (Throwable t) {
                    Cause cause = Cause.of(t);
                    if (logger.isTraceEnabled()) {
                        logger.trace("operation=orElse stage=failure_capture cause_type={} message={}",
                            t.getClass().getSimpleName(), cause.message());
                    }
                    return CompletableFuture.completedFuture(Outcome.failure(cause));
                }
            }
            return CompletableFuture.completedFuture(outcome);
        });
        return new AsyncOutcome<>(result);
    }

    /**
     * Invokes {@code supplier} on the given {@code executor} to produce a fallback
     * {@code AsyncOutcome<T>} if this is a {@code Failure}.
     *
     * <p>The supplier is invoked on the specified executor. Short-circuits on {@code Success}.
     * Exceptions from the supplier are captured as {@code Failure(Cause.of(throwable))}.
     *
     * @param supplier the supplier producing a fallback {@code AsyncOutcome} (must not be null)
     * @param executor the executor to run the supplier on (must not be null)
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
    public AsyncOutcome<T> orElse(Outcome.CheckedSupplier<? extends AsyncOutcome<T>> supplier, Executor executor) {
        Objects.requireNonNull(supplier, "supplier must not be null");
        Objects.requireNonNull(executor, "executor must not be null");
        if (logger.isTraceEnabled()) {
            logger.trace("operation=orElse stage=executor_handoff executor={}",
                executor.getClass().getSimpleName());
        }
        CompletableFuture<Outcome<T>> result = future.thenComposeAsync(outcome -> {
            if (outcome.isFailure()) {
                try {
                    AsyncOutcome<T> fallback = supplier.get();
                    Objects.requireNonNull(fallback, "supplier returned null AsyncOutcome");
                    return fallback.toCompletableFuture();
                } catch (Throwable t) {
                    Cause cause = Cause.of(t);
                    if (logger.isTraceEnabled()) {
                        logger.trace("operation=orElse stage=failure_capture cause_type={} message={}",
                            t.getClass().getSimpleName(), cause.message());
                    }
                    return CompletableFuture.completedFuture(Outcome.failure(cause));
                }
            }
            return CompletableFuture.completedFuture(outcome);
        }, executor);
        return new AsyncOutcome<>(result);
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
        return new AsyncOutcome<>(future.thenApply(outcome -> {
            if (logger.isTraceEnabled()) {
                logger.trace("operation=fold stage=chain_complete outcome={}",
                    outcome.isSuccess() ? "success" : "failure");
            }
            try {
                return outcome.fold(failureMapper, successMapper);
            } catch (Throwable t) {
                Cause cause = Cause.of(t);
                if (logger.isTraceEnabled()) {
                    logger.trace("operation=fold stage=failure_capture cause_type={} message={}",
                        t.getClass().getSimpleName(), cause.message());
                }
                return Outcome.failure(cause);
            }
        }));
    }

    /**
     * Maps both branches to a common type {@code R} on the given {@code executor}.
     *
     * <p>The selected mapper runs on the specified executor. Exceptions are captured as
     * {@code Failure(Cause.of(throwable))}.
     *
     * @param failureMapper the function to apply on {@code Failure} (must not be null)
     * @param successMapper the function to apply on {@code Success} (must not be null)
     * @param executor the executor to run the mapper on (must not be null)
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
        if (logger.isTraceEnabled()) {
            logger.trace("operation=fold stage=executor_handoff executor={}",
                executor.getClass().getSimpleName());
        }
        return new AsyncOutcome<>(future.thenApplyAsync(outcome -> {
            if (logger.isTraceEnabled()) {
                logger.trace("operation=fold stage=chain_complete outcome={}",
                    outcome.isSuccess() ? "success" : "failure");
            }
            try {
                return outcome.fold(failureMapper, successMapper);
            } catch (Throwable t) {
                Cause cause = Cause.of(t);
                if (logger.isTraceEnabled()) {
                    logger.trace("operation=fold stage=failure_capture cause_type={} message={}",
                        t.getClass().getSimpleName(), cause.message());
                }
                return Outcome.failure(cause);
            }
        }, executor));
    }

    /**
     * Blocks until completion and returns the resolved {@code Outcome<T>}.
     *
     * <p>Never throws for user-code errors, never returns null. Uses {@code future.join()} —
     * safe because the CF invariant guarantees the internal future never completes exceptionally
     * for user-code errors. A {@code CompletionException} from a truly unexpected infrastructure
     * failure is intentionally propagated.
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
        Outcome<T> result = future.join();
        if (logger.isTraceEnabled()) {
            logger.trace("operation=join stage=chain_complete outcome={}",
                result.isSuccess() ? "success" : "failure");
        }
        return result;
    }

    /**
     * Blocks up to {@code timeout} and returns the resolved {@code Outcome<T>}.
     *
     * <p>Never throws. If the computation does not complete within the timeout, returns
     * {@code Failure(Cause.of("Timeout after " + timeout))}. Handles interruption and
     * execution exceptions gracefully:
     *
     * <ul>
     *   <li>Timeout → {@code Failure(Cause.of("Timeout after " + timeout))}</li>
     *   <li>Interruption → re-interrupts thread, returns {@code Failure(Cause.of(e))}</li>
     *   <li>ExecutionException → returns {@code Failure(Cause.of(cause))} (defensive; should not
     *       occur due to CF invariant)</li>
     * </ul>
     *
     * @param timeout the maximum time to wait (must not be null)
     * @return the resolved {@code Outcome<T>}, or a timeout/error {@code Failure}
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
        Outcome<T> result;
        try {
            result = future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            result = Outcome.failure(Cause.of("Timeout after " + timeout));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            result = Outcome.failure(Cause.of(e));
        } catch (ExecutionException e) {
            // Should not happen — our CF invariant prevents exceptional completion for user code
            result = Outcome.failure(Cause.of(e.getCause() != null ? e.getCause() : e));
        }
        if (logger.isTraceEnabled()) {
            logger.trace("operation=join stage=chain_complete outcome={}",
                result.isSuccess() ? "success" : "failure");
        }
        return result;
    }

    // --- Conversions ---

    /**
     * Returns the underlying {@code CompletableFuture<Outcome<T>>}.
     *
     * <p>This is a <em>lossless</em> conversion — the full {@code Outcome<T>} (including
     * the {@link Cause} on failure) is preserved in the future's result type. The CF never
     * completes exceptionally for user-code errors (NFR10).
     *
     * <p>Use this when you need to interop with APIs that accept {@code CompletableFuture}.
     * For a lossy conversion that unwraps the outcome, see {@link #toCompletionStage()}.
     *
     * @return the underlying {@code CompletableFuture<Outcome<T>>}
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
        return future;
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

    // --- Static combinators ---

    /**
     * Combines two {@code AsyncOutcome}s in parallel, fail-fast on the first {@code Failure}
     * (checked left to right after all complete).
     *
     * <p>Uses {@code CompletableFuture.allOf} internally — no polling. All inputs run
     * concurrently; their results are collected only after all have completed.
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
     * // One fails — first failure (left to right) is returned
     * AsyncOutcome<Tuple2<String, Integer>> failed = AsyncOutcome.zip(
     *     AsyncOutcome.failure(Cause.of("err1")), AsyncOutcome.success(42));
     * // failed resolves to Failure(Cause("err1"))
     * }</pre>
     */
    public static <T1, T2> AsyncOutcome<Tuple2<T1, T2>> zip(
            AsyncOutcome<T1> ao1, AsyncOutcome<T2> ao2) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        return new AsyncOutcome<>(
            CompletableFuture.allOf(ao1.future, ao2.future).thenApply(ignored -> {
                Outcome<T1> r1 = ao1.future.join();
                Outcome<T2> r2 = ao2.future.join();
                if (r1.isFailure()) return Outcome.failure(((Outcome.Failure<T1>) r1).cause());
                if (r2.isFailure()) return Outcome.failure(((Outcome.Failure<T2>) r2).cause());
                return Outcome.success(Tuple.of(
                    ((Outcome.Success<T1>) r1).value(),
                    ((Outcome.Success<T2>) r2).value()
                ));
            })
        );
    }

    /**
     * Combines three {@code AsyncOutcome}s in parallel, fail-fast on the first {@code Failure}
     * (checked left to right).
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
            AsyncOutcome<T1> ao1, AsyncOutcome<T2> ao2, AsyncOutcome<T3> ao3) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        return new AsyncOutcome<>(
            CompletableFuture.allOf(ao1.future, ao2.future, ao3.future).thenApply(ignored -> {
                Outcome<T1> r1 = ao1.future.join();
                Outcome<T2> r2 = ao2.future.join();
                Outcome<T3> r3 = ao3.future.join();
                if (r1.isFailure()) return Outcome.failure(((Outcome.Failure<T1>) r1).cause());
                if (r2.isFailure()) return Outcome.failure(((Outcome.Failure<T2>) r2).cause());
                if (r3.isFailure()) return Outcome.failure(((Outcome.Failure<T3>) r3).cause());
                return Outcome.success(Tuple.of(
                    ((Outcome.Success<T1>) r1).value(),
                    ((Outcome.Success<T2>) r2).value(),
                    ((Outcome.Success<T3>) r3).value()
                ));
            })
        );
    }

    /**
     * Combines four {@code AsyncOutcome}s in parallel, fail-fast on the first {@code Failure}
     * (checked left to right).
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
            AsyncOutcome<T1> ao1, AsyncOutcome<T2> ao2,
            AsyncOutcome<T3> ao3, AsyncOutcome<T4> ao4) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        Objects.requireNonNull(ao4, "ao4 must not be null");
        return new AsyncOutcome<>(
            CompletableFuture.allOf(ao1.future, ao2.future, ao3.future, ao4.future)
                .thenApply(ignored -> {
                    Outcome<T1> r1 = ao1.future.join();
                    Outcome<T2> r2 = ao2.future.join();
                    Outcome<T3> r3 = ao3.future.join();
                    Outcome<T4> r4 = ao4.future.join();
                    if (r1.isFailure()) return Outcome.failure(((Outcome.Failure<T1>) r1).cause());
                    if (r2.isFailure()) return Outcome.failure(((Outcome.Failure<T2>) r2).cause());
                    if (r3.isFailure()) return Outcome.failure(((Outcome.Failure<T3>) r3).cause());
                    if (r4.isFailure()) return Outcome.failure(((Outcome.Failure<T4>) r4).cause());
                    return Outcome.success(Tuple.of(
                        ((Outcome.Success<T1>) r1).value(),
                        ((Outcome.Success<T2>) r2).value(),
                        ((Outcome.Success<T3>) r3).value(),
                        ((Outcome.Success<T4>) r4).value()
                    ));
                })
        );
    }

    /**
     * Combines five {@code AsyncOutcome}s in parallel, fail-fast on the first {@code Failure}
     * (checked left to right).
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
            AsyncOutcome<T1> ao1, AsyncOutcome<T2> ao2, AsyncOutcome<T3> ao3,
            AsyncOutcome<T4> ao4, AsyncOutcome<T5> ao5) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        Objects.requireNonNull(ao4, "ao4 must not be null");
        Objects.requireNonNull(ao5, "ao5 must not be null");
        return new AsyncOutcome<>(
            CompletableFuture.allOf(ao1.future, ao2.future, ao3.future, ao4.future, ao5.future)
                .thenApply(ignored -> {
                    Outcome<T1> r1 = ao1.future.join();
                    Outcome<T2> r2 = ao2.future.join();
                    Outcome<T3> r3 = ao3.future.join();
                    Outcome<T4> r4 = ao4.future.join();
                    Outcome<T5> r5 = ao5.future.join();
                    if (r1.isFailure()) return Outcome.failure(((Outcome.Failure<T1>) r1).cause());
                    if (r2.isFailure()) return Outcome.failure(((Outcome.Failure<T2>) r2).cause());
                    if (r3.isFailure()) return Outcome.failure(((Outcome.Failure<T3>) r3).cause());
                    if (r4.isFailure()) return Outcome.failure(((Outcome.Failure<T4>) r4).cause());
                    if (r5.isFailure()) return Outcome.failure(((Outcome.Failure<T5>) r5).cause());
                    return Outcome.success(Tuple.of(
                        ((Outcome.Success<T1>) r1).value(),
                        ((Outcome.Success<T2>) r2).value(),
                        ((Outcome.Success<T3>) r3).value(),
                        ((Outcome.Success<T4>) r4).value(),
                        ((Outcome.Success<T5>) r5).value()
                    ));
                })
        );
    }

    /**
     * Combines six {@code AsyncOutcome}s in parallel, fail-fast on the first {@code Failure}
     * (checked left to right).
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
            AsyncOutcome<T1> ao1, AsyncOutcome<T2> ao2, AsyncOutcome<T3> ao3,
            AsyncOutcome<T4> ao4, AsyncOutcome<T5> ao5, AsyncOutcome<T6> ao6) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        Objects.requireNonNull(ao4, "ao4 must not be null");
        Objects.requireNonNull(ao5, "ao5 must not be null");
        Objects.requireNonNull(ao6, "ao6 must not be null");
        return new AsyncOutcome<>(
            CompletableFuture.allOf(
                ao1.future, ao2.future, ao3.future, ao4.future, ao5.future, ao6.future)
                .thenApply(ignored -> {
                    Outcome<T1> r1 = ao1.future.join();
                    Outcome<T2> r2 = ao2.future.join();
                    Outcome<T3> r3 = ao3.future.join();
                    Outcome<T4> r4 = ao4.future.join();
                    Outcome<T5> r5 = ao5.future.join();
                    Outcome<T6> r6 = ao6.future.join();
                    if (r1.isFailure()) return Outcome.failure(((Outcome.Failure<T1>) r1).cause());
                    if (r2.isFailure()) return Outcome.failure(((Outcome.Failure<T2>) r2).cause());
                    if (r3.isFailure()) return Outcome.failure(((Outcome.Failure<T3>) r3).cause());
                    if (r4.isFailure()) return Outcome.failure(((Outcome.Failure<T4>) r4).cause());
                    if (r5.isFailure()) return Outcome.failure(((Outcome.Failure<T5>) r5).cause());
                    if (r6.isFailure()) return Outcome.failure(((Outcome.Failure<T6>) r6).cause());
                    return Outcome.success(Tuple.of(
                        ((Outcome.Success<T1>) r1).value(),
                        ((Outcome.Success<T2>) r2).value(),
                        ((Outcome.Success<T3>) r3).value(),
                        ((Outcome.Success<T4>) r4).value(),
                        ((Outcome.Success<T5>) r5).value(),
                        ((Outcome.Success<T6>) r6).value()
                    ));
                })
        );
    }

    /**
     * Combines seven {@code AsyncOutcome}s in parallel, fail-fast on the first {@code Failure}
     * (checked left to right).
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
            AsyncOutcome<T1> ao1, AsyncOutcome<T2> ao2, AsyncOutcome<T3> ao3, AsyncOutcome<T4> ao4,
            AsyncOutcome<T5> ao5, AsyncOutcome<T6> ao6, AsyncOutcome<T7> ao7) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        Objects.requireNonNull(ao4, "ao4 must not be null");
        Objects.requireNonNull(ao5, "ao5 must not be null");
        Objects.requireNonNull(ao6, "ao6 must not be null");
        Objects.requireNonNull(ao7, "ao7 must not be null");
        return new AsyncOutcome<>(
            CompletableFuture.allOf(
                ao1.future, ao2.future, ao3.future, ao4.future,
                ao5.future, ao6.future, ao7.future)
                .thenApply(ignored -> {
                    Outcome<T1> r1 = ao1.future.join();
                    Outcome<T2> r2 = ao2.future.join();
                    Outcome<T3> r3 = ao3.future.join();
                    Outcome<T4> r4 = ao4.future.join();
                    Outcome<T5> r5 = ao5.future.join();
                    Outcome<T6> r6 = ao6.future.join();
                    Outcome<T7> r7 = ao7.future.join();
                    if (r1.isFailure()) return Outcome.failure(((Outcome.Failure<T1>) r1).cause());
                    if (r2.isFailure()) return Outcome.failure(((Outcome.Failure<T2>) r2).cause());
                    if (r3.isFailure()) return Outcome.failure(((Outcome.Failure<T3>) r3).cause());
                    if (r4.isFailure()) return Outcome.failure(((Outcome.Failure<T4>) r4).cause());
                    if (r5.isFailure()) return Outcome.failure(((Outcome.Failure<T5>) r5).cause());
                    if (r6.isFailure()) return Outcome.failure(((Outcome.Failure<T6>) r6).cause());
                    if (r7.isFailure()) return Outcome.failure(((Outcome.Failure<T7>) r7).cause());
                    return Outcome.success(Tuple.of(
                        ((Outcome.Success<T1>) r1).value(),
                        ((Outcome.Success<T2>) r2).value(),
                        ((Outcome.Success<T3>) r3).value(),
                        ((Outcome.Success<T4>) r4).value(),
                        ((Outcome.Success<T5>) r5).value(),
                        ((Outcome.Success<T6>) r6).value(),
                        ((Outcome.Success<T7>) r7).value()
                    ));
                })
        );
    }

    /**
     * Combines eight {@code AsyncOutcome}s in parallel, fail-fast on the first {@code Failure}
     * (checked left to right).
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
            AsyncOutcome<T1> ao1, AsyncOutcome<T2> ao2, AsyncOutcome<T3> ao3, AsyncOutcome<T4> ao4,
            AsyncOutcome<T5> ao5, AsyncOutcome<T6> ao6, AsyncOutcome<T7> ao7, AsyncOutcome<T8> ao8) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        Objects.requireNonNull(ao4, "ao4 must not be null");
        Objects.requireNonNull(ao5, "ao5 must not be null");
        Objects.requireNonNull(ao6, "ao6 must not be null");
        Objects.requireNonNull(ao7, "ao7 must not be null");
        Objects.requireNonNull(ao8, "ao8 must not be null");
        return new AsyncOutcome<>(
            CompletableFuture.allOf(
                ao1.future, ao2.future, ao3.future, ao4.future,
                ao5.future, ao6.future, ao7.future, ao8.future)
                .thenApply(ignored -> {
                    Outcome<T1> r1 = ao1.future.join();
                    Outcome<T2> r2 = ao2.future.join();
                    Outcome<T3> r3 = ao3.future.join();
                    Outcome<T4> r4 = ao4.future.join();
                    Outcome<T5> r5 = ao5.future.join();
                    Outcome<T6> r6 = ao6.future.join();
                    Outcome<T7> r7 = ao7.future.join();
                    Outcome<T8> r8 = ao8.future.join();
                    if (r1.isFailure()) return Outcome.failure(((Outcome.Failure<T1>) r1).cause());
                    if (r2.isFailure()) return Outcome.failure(((Outcome.Failure<T2>) r2).cause());
                    if (r3.isFailure()) return Outcome.failure(((Outcome.Failure<T3>) r3).cause());
                    if (r4.isFailure()) return Outcome.failure(((Outcome.Failure<T4>) r4).cause());
                    if (r5.isFailure()) return Outcome.failure(((Outcome.Failure<T5>) r5).cause());
                    if (r6.isFailure()) return Outcome.failure(((Outcome.Failure<T6>) r6).cause());
                    if (r7.isFailure()) return Outcome.failure(((Outcome.Failure<T7>) r7).cause());
                    if (r8.isFailure()) return Outcome.failure(((Outcome.Failure<T8>) r8).cause());
                    return Outcome.success(Tuple.of(
                        ((Outcome.Success<T1>) r1).value(),
                        ((Outcome.Success<T2>) r2).value(),
                        ((Outcome.Success<T3>) r3).value(),
                        ((Outcome.Success<T4>) r4).value(),
                        ((Outcome.Success<T5>) r5).value(),
                        ((Outcome.Success<T6>) r6).value(),
                        ((Outcome.Success<T7>) r7).value(),
                        ((Outcome.Success<T8>) r8).value()
                    ));
                })
        );
    }

    /**
     * Sequences a collection of {@code AsyncOutcome}s in parallel, fail-fast (left-to-right check).
     *
     * <p>All inputs run concurrently via {@code CompletableFuture.allOf}. After all complete,
     * results are checked left to right — the first {@code Failure} is returned. If all succeed,
     * the values are collected into a {@code Seq<T>}.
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
     * // One fails — first failure returned
     * AsyncOutcome<Seq<String>> failed = AsyncOutcome.sequence(
     *     List.of(AsyncOutcome.success("a"), AsyncOutcome.failure(Cause.of("err"))));
     * // failed resolves to Failure(Cause("err"))
     *
     * // Empty collection — returns empty Seq
     * AsyncOutcome<Seq<String>> empty = AsyncOutcome.sequence(List.empty());
     * // empty resolves to Success(List())
     * }</pre>
     */
    public static <T> AsyncOutcome<Seq<T>> sequence(Iterable<AsyncOutcome<T>> asyncOutcomes) {
        Objects.requireNonNull(asyncOutcomes, "asyncOutcomes must not be null");
        ArrayList<AsyncOutcome<T>> list = new ArrayList<>();
        for (AsyncOutcome<T> ao : asyncOutcomes) {
            Objects.requireNonNull(ao, "asyncOutcomes must not contain null");
            list.add(ao);
        }
        if (list.isEmpty()) {
            return AsyncOutcome.success(List.empty());
        }
        CompletableFuture<?>[] futures = list.stream()
            .map(ao -> ao.future)
            .toArray(CompletableFuture[]::new);
        return new AsyncOutcome<>(CompletableFuture.allOf(futures).thenApply(ignored -> {
            ArrayList<T> values = new ArrayList<>();
            for (AsyncOutcome<T> ao : list) {
                Outcome<T> outcome = ao.future.join();
                if (outcome.isFailure())
                    return Outcome.<Seq<T>>failure(((Outcome.Failure<T>) outcome).cause());
                values.add(((Outcome.Success<T>) outcome).value());
            }
            return Outcome.success(List.ofAll(values));
        }));
    }

    /**
     * Applies {@code mapper} to each element producing {@code AsyncOutcome}s, runs them in
     * parallel via {@code allOf}, then sequences results fail-fast (left-to-right).
     *
     * <p>This is equivalent to mapping each element to an {@code AsyncOutcome} and then calling
     * {@link #sequence}. If the mapper throws for any element, the exception is captured as an
     * immediate {@code Failure} — remaining elements are not mapped.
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
    @SuppressWarnings("java:S1181")
    public static <A, T> AsyncOutcome<Seq<T>> traverse(
            Iterable<A> elements,
            Outcome.CheckedFunction<? super A, ? extends AsyncOutcome<T>> mapper) {
        Objects.requireNonNull(elements, "elements must not be null");
        Objects.requireNonNull(mapper, "mapper must not be null");
        ArrayList<AsyncOutcome<T>> list = new ArrayList<>();
        for (A a : elements) {
            AsyncOutcome<T> ao;
            try {
                ao = mapper.apply(a);
            } catch (Throwable t) {
                return AsyncOutcome.failure(Cause.of(t));
            }
            Objects.requireNonNull(ao, "mapper returned null AsyncOutcome");
            list.add(ao);
        }
        if (list.isEmpty()) {
            return AsyncOutcome.success(List.empty());
        }
        CompletableFuture<?>[] futures = list.stream()
            .map(ao -> ao.future)
            .toArray(CompletableFuture[]::new);
        return new AsyncOutcome<>(CompletableFuture.allOf(futures).thenApply(ignored -> {
            ArrayList<T> values = new ArrayList<>();
            for (AsyncOutcome<T> ao : list) {
                Outcome<T> outcome = ao.future.join();
                if (outcome.isFailure())
                    return Outcome.<Seq<T>>failure(((Outcome.Failure<T>) outcome).cause());
                values.add(((Outcome.Success<T>) outcome).value());
            }
            return Outcome.success(List.ofAll(values));
        }));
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
            AsyncOutcome<T1> ao1, AsyncOutcome<T2> ao2) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        return new AsyncOutcome<>(
            CompletableFuture.allOf(ao1.future, ao2.future).thenApply(ignored -> {
                Outcome<T1> r1 = ao1.future.join();
                Outcome<T2> r2 = ao2.future.join();
                ArrayList<Cause> errors = new ArrayList<>();
                if (r1.isFailure()) errors.add(((Outcome.Failure<T1>) r1).cause());
                if (r2.isFailure()) errors.add(((Outcome.Failure<T2>) r2).cause());
                if (!errors.isEmpty()) return Outcome.failure(Cause.all(errors));
                return Outcome.success(Tuple.of(
                    ((Outcome.Success<T1>) r1).value(),
                    ((Outcome.Success<T2>) r2).value()
                ));
            })
        );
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
            AsyncOutcome<T1> ao1, AsyncOutcome<T2> ao2, AsyncOutcome<T3> ao3) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        return new AsyncOutcome<>(
            CompletableFuture.allOf(ao1.future, ao2.future, ao3.future).thenApply(ignored -> {
                Outcome<T1> r1 = ao1.future.join();
                Outcome<T2> r2 = ao2.future.join();
                Outcome<T3> r3 = ao3.future.join();
                ArrayList<Cause> errors = new ArrayList<>();
                if (r1.isFailure()) errors.add(((Outcome.Failure<T1>) r1).cause());
                if (r2.isFailure()) errors.add(((Outcome.Failure<T2>) r2).cause());
                if (r3.isFailure()) errors.add(((Outcome.Failure<T3>) r3).cause());
                if (!errors.isEmpty()) return Outcome.failure(Cause.all(errors));
                return Outcome.success(Tuple.of(
                    ((Outcome.Success<T1>) r1).value(),
                    ((Outcome.Success<T2>) r2).value(),
                    ((Outcome.Success<T3>) r3).value()
                ));
            })
        );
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
            AsyncOutcome<T1> ao1, AsyncOutcome<T2> ao2, AsyncOutcome<T3> ao3, AsyncOutcome<T4> ao4) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        Objects.requireNonNull(ao4, "ao4 must not be null");
        return new AsyncOutcome<>(
            CompletableFuture.allOf(ao1.future, ao2.future, ao3.future, ao4.future).thenApply(ignored -> {
                Outcome<T1> r1 = ao1.future.join();
                Outcome<T2> r2 = ao2.future.join();
                Outcome<T3> r3 = ao3.future.join();
                Outcome<T4> r4 = ao4.future.join();
                ArrayList<Cause> errors = new ArrayList<>();
                if (r1.isFailure()) errors.add(((Outcome.Failure<T1>) r1).cause());
                if (r2.isFailure()) errors.add(((Outcome.Failure<T2>) r2).cause());
                if (r3.isFailure()) errors.add(((Outcome.Failure<T3>) r3).cause());
                if (r4.isFailure()) errors.add(((Outcome.Failure<T4>) r4).cause());
                if (!errors.isEmpty()) return Outcome.failure(Cause.all(errors));
                return Outcome.success(Tuple.of(
                    ((Outcome.Success<T1>) r1).value(),
                    ((Outcome.Success<T2>) r2).value(),
                    ((Outcome.Success<T3>) r3).value(),
                    ((Outcome.Success<T4>) r4).value()
                ));
            })
        );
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
            AsyncOutcome<T1> ao1, AsyncOutcome<T2> ao2, AsyncOutcome<T3> ao3,
            AsyncOutcome<T4> ao4, AsyncOutcome<T5> ao5) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        Objects.requireNonNull(ao4, "ao4 must not be null");
        Objects.requireNonNull(ao5, "ao5 must not be null");
        return new AsyncOutcome<>(
            CompletableFuture.allOf(ao1.future, ao2.future, ao3.future, ao4.future, ao5.future)
                .thenApply(ignored -> {
                    Outcome<T1> r1 = ao1.future.join();
                    Outcome<T2> r2 = ao2.future.join();
                    Outcome<T3> r3 = ao3.future.join();
                    Outcome<T4> r4 = ao4.future.join();
                    Outcome<T5> r5 = ao5.future.join();
                    ArrayList<Cause> errors = new ArrayList<>();
                    if (r1.isFailure()) errors.add(((Outcome.Failure<T1>) r1).cause());
                    if (r2.isFailure()) errors.add(((Outcome.Failure<T2>) r2).cause());
                    if (r3.isFailure()) errors.add(((Outcome.Failure<T3>) r3).cause());
                    if (r4.isFailure()) errors.add(((Outcome.Failure<T4>) r4).cause());
                    if (r5.isFailure()) errors.add(((Outcome.Failure<T5>) r5).cause());
                    if (!errors.isEmpty()) return Outcome.failure(Cause.all(errors));
                    return Outcome.success(Tuple.of(
                        ((Outcome.Success<T1>) r1).value(),
                        ((Outcome.Success<T2>) r2).value(),
                        ((Outcome.Success<T3>) r3).value(),
                        ((Outcome.Success<T4>) r4).value(),
                        ((Outcome.Success<T5>) r5).value()
                    ));
                })
        );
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
            AsyncOutcome<T1> ao1, AsyncOutcome<T2> ao2, AsyncOutcome<T3> ao3,
            AsyncOutcome<T4> ao4, AsyncOutcome<T5> ao5, AsyncOutcome<T6> ao6) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        Objects.requireNonNull(ao4, "ao4 must not be null");
        Objects.requireNonNull(ao5, "ao5 must not be null");
        Objects.requireNonNull(ao6, "ao6 must not be null");
        return new AsyncOutcome<>(
            CompletableFuture.allOf(ao1.future, ao2.future, ao3.future, ao4.future, ao5.future, ao6.future)
                .thenApply(ignored -> {
                    Outcome<T1> r1 = ao1.future.join();
                    Outcome<T2> r2 = ao2.future.join();
                    Outcome<T3> r3 = ao3.future.join();
                    Outcome<T4> r4 = ao4.future.join();
                    Outcome<T5> r5 = ao5.future.join();
                    Outcome<T6> r6 = ao6.future.join();
                    ArrayList<Cause> errors = new ArrayList<>();
                    if (r1.isFailure()) errors.add(((Outcome.Failure<T1>) r1).cause());
                    if (r2.isFailure()) errors.add(((Outcome.Failure<T2>) r2).cause());
                    if (r3.isFailure()) errors.add(((Outcome.Failure<T3>) r3).cause());
                    if (r4.isFailure()) errors.add(((Outcome.Failure<T4>) r4).cause());
                    if (r5.isFailure()) errors.add(((Outcome.Failure<T5>) r5).cause());
                    if (r6.isFailure()) errors.add(((Outcome.Failure<T6>) r6).cause());
                    if (!errors.isEmpty()) return Outcome.failure(Cause.all(errors));
                    return Outcome.success(Tuple.of(
                        ((Outcome.Success<T1>) r1).value(),
                        ((Outcome.Success<T2>) r2).value(),
                        ((Outcome.Success<T3>) r3).value(),
                        ((Outcome.Success<T4>) r4).value(),
                        ((Outcome.Success<T5>) r5).value(),
                        ((Outcome.Success<T6>) r6).value()
                    ));
                })
        );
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
            AsyncOutcome<T1> ao1, AsyncOutcome<T2> ao2, AsyncOutcome<T3> ao3,
            AsyncOutcome<T4> ao4, AsyncOutcome<T5> ao5, AsyncOutcome<T6> ao6, AsyncOutcome<T7> ao7) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        Objects.requireNonNull(ao4, "ao4 must not be null");
        Objects.requireNonNull(ao5, "ao5 must not be null");
        Objects.requireNonNull(ao6, "ao6 must not be null");
        Objects.requireNonNull(ao7, "ao7 must not be null");
        return new AsyncOutcome<>(
            CompletableFuture.allOf(
                ao1.future, ao2.future, ao3.future, ao4.future, ao5.future, ao6.future, ao7.future)
                .thenApply(ignored -> {
                    Outcome<T1> r1 = ao1.future.join();
                    Outcome<T2> r2 = ao2.future.join();
                    Outcome<T3> r3 = ao3.future.join();
                    Outcome<T4> r4 = ao4.future.join();
                    Outcome<T5> r5 = ao5.future.join();
                    Outcome<T6> r6 = ao6.future.join();
                    Outcome<T7> r7 = ao7.future.join();
                    ArrayList<Cause> errors = new ArrayList<>();
                    if (r1.isFailure()) errors.add(((Outcome.Failure<T1>) r1).cause());
                    if (r2.isFailure()) errors.add(((Outcome.Failure<T2>) r2).cause());
                    if (r3.isFailure()) errors.add(((Outcome.Failure<T3>) r3).cause());
                    if (r4.isFailure()) errors.add(((Outcome.Failure<T4>) r4).cause());
                    if (r5.isFailure()) errors.add(((Outcome.Failure<T5>) r5).cause());
                    if (r6.isFailure()) errors.add(((Outcome.Failure<T6>) r6).cause());
                    if (r7.isFailure()) errors.add(((Outcome.Failure<T7>) r7).cause());
                    if (!errors.isEmpty()) return Outcome.failure(Cause.all(errors));
                    return Outcome.success(Tuple.of(
                        ((Outcome.Success<T1>) r1).value(),
                        ((Outcome.Success<T2>) r2).value(),
                        ((Outcome.Success<T3>) r3).value(),
                        ((Outcome.Success<T4>) r4).value(),
                        ((Outcome.Success<T5>) r5).value(),
                        ((Outcome.Success<T6>) r6).value(),
                        ((Outcome.Success<T7>) r7).value()
                    ));
                })
        );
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
            AsyncOutcome<T1> ao1, AsyncOutcome<T2> ao2, AsyncOutcome<T3> ao3,
            AsyncOutcome<T4> ao4, AsyncOutcome<T5> ao5, AsyncOutcome<T6> ao6,
            AsyncOutcome<T7> ao7, AsyncOutcome<T8> ao8) {
        Objects.requireNonNull(ao1, "ao1 must not be null");
        Objects.requireNonNull(ao2, "ao2 must not be null");
        Objects.requireNonNull(ao3, "ao3 must not be null");
        Objects.requireNonNull(ao4, "ao4 must not be null");
        Objects.requireNonNull(ao5, "ao5 must not be null");
        Objects.requireNonNull(ao6, "ao6 must not be null");
        Objects.requireNonNull(ao7, "ao7 must not be null");
        Objects.requireNonNull(ao8, "ao8 must not be null");
        return new AsyncOutcome<>(
            CompletableFuture.allOf(
                ao1.future, ao2.future, ao3.future, ao4.future,
                ao5.future, ao6.future, ao7.future, ao8.future)
                .thenApply(ignored -> {
                    Outcome<T1> r1 = ao1.future.join();
                    Outcome<T2> r2 = ao2.future.join();
                    Outcome<T3> r3 = ao3.future.join();
                    Outcome<T4> r4 = ao4.future.join();
                    Outcome<T5> r5 = ao5.future.join();
                    Outcome<T6> r6 = ao6.future.join();
                    Outcome<T7> r7 = ao7.future.join();
                    Outcome<T8> r8 = ao8.future.join();
                    ArrayList<Cause> errors = new ArrayList<>();
                    if (r1.isFailure()) errors.add(((Outcome.Failure<T1>) r1).cause());
                    if (r2.isFailure()) errors.add(((Outcome.Failure<T2>) r2).cause());
                    if (r3.isFailure()) errors.add(((Outcome.Failure<T3>) r3).cause());
                    if (r4.isFailure()) errors.add(((Outcome.Failure<T4>) r4).cause());
                    if (r5.isFailure()) errors.add(((Outcome.Failure<T5>) r5).cause());
                    if (r6.isFailure()) errors.add(((Outcome.Failure<T6>) r6).cause());
                    if (r7.isFailure()) errors.add(((Outcome.Failure<T7>) r7).cause());
                    if (r8.isFailure()) errors.add(((Outcome.Failure<T8>) r8).cause());
                    if (!errors.isEmpty()) return Outcome.failure(Cause.all(errors));
                    return Outcome.success(Tuple.of(
                        ((Outcome.Success<T1>) r1).value(),
                        ((Outcome.Success<T2>) r2).value(),
                        ((Outcome.Success<T3>) r3).value(),
                        ((Outcome.Success<T4>) r4).value(),
                        ((Outcome.Success<T5>) r5).value(),
                        ((Outcome.Success<T6>) r6).value(),
                        ((Outcome.Success<T7>) r7).value(),
                        ((Outcome.Success<T8>) r8).value()
                    ));
                })
        );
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
    public static <T> AsyncOutcome<Seq<T>> sequenceAccumulating(Iterable<AsyncOutcome<T>> asyncOutcomes) {
        Objects.requireNonNull(asyncOutcomes, "asyncOutcomes must not be null");
        ArrayList<AsyncOutcome<T>> list = new ArrayList<>();
        for (AsyncOutcome<T> ao : asyncOutcomes) {
            Objects.requireNonNull(ao, "asyncOutcomes must not contain null");
            list.add(ao);
        }
        if (list.isEmpty()) {
            return AsyncOutcome.success(List.empty());
        }
        CompletableFuture<?>[] futures = list.stream()
            .map(ao -> ao.future)
            .toArray(CompletableFuture[]::new);
        return new AsyncOutcome<>(CompletableFuture.allOf(futures).thenApply(ignored -> {
            ArrayList<T> values = new ArrayList<>();
            ArrayList<Cause> errors = new ArrayList<>();
            for (AsyncOutcome<T> ao : list) {
                Outcome<T> outcome = ao.future.join();
                if (outcome.isFailure()) errors.add(((Outcome.Failure<T>) outcome).cause());
                else values.add(((Outcome.Success<T>) outcome).value());
            }
            if (!errors.isEmpty()) return Outcome.<Seq<T>>failure(Cause.all(errors));
            return Outcome.success(List.ofAll(values));
        }));
    }

    /**
     * Applies {@code mapper} to each element producing {@code AsyncOutcome}s, runs them in
     * parallel via {@code allOf}, then accumulates ALL errors (mapper exceptions + async Failures).
     *
     * <p>Unlike the fail-fast {@link #traverse}, this does <em>not</em> short-circuit on mapper
     * exceptions — all elements are mapped, and all errors (from both mapper exceptions and
     * async failures) are collected into a {@link CompositeCause}.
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
    @SuppressWarnings("java:S1181")
    public static <A, T> AsyncOutcome<Seq<T>> traverseAccumulating(
            Iterable<A> elements,
            Outcome.CheckedFunction<? super A, ? extends AsyncOutcome<T>> mapper) {
        Objects.requireNonNull(elements, "elements must not be null");
        Objects.requireNonNull(mapper, "mapper must not be null");
        ArrayList<AsyncOutcome<T>> list = new ArrayList<>();
        ArrayList<Cause> earlyErrors = new ArrayList<>();
        for (A a : elements) {
            try {
                AsyncOutcome<T> ao = mapper.apply(a);
                Objects.requireNonNull(ao, "mapper returned null AsyncOutcome");
                list.add(ao);
            } catch (Throwable t) {
                earlyErrors.add(Cause.of(t));
                // NO isFatal check — AsyncOutcome convention (NFR10 / story 3.2 design decision)
            }
        }
        if (list.isEmpty() && earlyErrors.isEmpty()) {
            return AsyncOutcome.success(List.empty());
        }
        if (list.isEmpty()) {
            return AsyncOutcome.failure(Cause.all(earlyErrors));
        }
        CompletableFuture<?>[] futures = list.stream()
            .map(ao -> ao.future)
            .toArray(CompletableFuture[]::new);
        return new AsyncOutcome<>(CompletableFuture.allOf(futures).thenApply(ignored -> {
            ArrayList<T> values = new ArrayList<>();
            ArrayList<Cause> errors = new ArrayList<>(earlyErrors);
            for (AsyncOutcome<T> ao : list) {
                Outcome<T> outcome = ao.future.join();
                if (outcome.isFailure()) errors.add(((Outcome.Failure<T>) outcome).cause());
                else values.add(((Outcome.Success<T>) outcome).value());
            }
            if (!errors.isEmpty()) return Outcome.<Seq<T>>failure(Cause.all(errors));
            return Outcome.success(List.ofAll(values));
        }));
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
     * all accumulated causes ({@link CompositeCause} if multiple, or a single {@link Cause} if only one).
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
    public static <T> AsyncOutcome<T> firstSuccess(AsyncOutcome<T>... asyncOutcomes) {
        Objects.requireNonNull(asyncOutcomes, "asyncOutcomes must not be null");
        if (asyncOutcomes.length == 0) throw new IllegalArgumentException("asyncOutcomes must not be empty");
        for (int i = 0; i < asyncOutcomes.length; i++) {
            Objects.requireNonNull(asyncOutcomes[i], "asyncOutcomes[" + i + "] must not be null");
        }
        CompletableFuture<Outcome<T>> result = new CompletableFuture<>();
        AtomicInteger remaining = new AtomicInteger(asyncOutcomes.length);
        ConcurrentLinkedQueue<Cause> failures = new ConcurrentLinkedQueue<>();
        for (AsyncOutcome<T> ao : asyncOutcomes) {
            ao.future.whenComplete((outcome, ignored) -> {
                if (outcome != null && outcome.isSuccess()) {
                    result.complete(outcome);
                } else {
                    if (outcome != null && outcome.isFailure()) {
                        failures.add(((Outcome.Failure<T>) outcome).cause());
                    }
                    if (remaining.decrementAndGet() == 0) {
                        result.complete(Outcome.failure(Cause.all(failures)));
                    }
                }
            });
        }
        return new AsyncOutcome<>(result);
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
    public static <T> AsyncOutcome<T> any(AsyncOutcome<T>... asyncOutcomes) {
        Objects.requireNonNull(asyncOutcomes, "asyncOutcomes must not be null");
        if (asyncOutcomes.length == 0) throw new IllegalArgumentException("asyncOutcomes must not be empty");
        for (int i = 0; i < asyncOutcomes.length; i++) {
            Objects.requireNonNull(asyncOutcomes[i], "asyncOutcomes[" + i + "] must not be null");
        }
        CompletableFuture<Outcome<T>> result = new CompletableFuture<>();
        for (AsyncOutcome<T> ao : asyncOutcomes) {
            ao.future.whenComplete((outcome, ignored) -> {
                if (outcome != null) result.complete(outcome);
            });
        }
        return new AsyncOutcome<>(result);
    }
}
