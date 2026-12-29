package cz.gil.outcome;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

import io.vavr.*;
import io.vavr.collection.List;
import io.vavr.collection.Seq;
import io.vavr.control.Either;
import io.vavr.control.Option;
import io.vavr.control.Try;
import io.vavr.control.Validation;

/**
 * A sealed result type representing either a successful value or a failure cause.
 *
 * <p>{@code Outcome<T>} is the core type of the Outcome library. It models computations
 * that may succeed with a value of type {@code T} or fail with a {@link Cause}.
 * Because it is sealed, the compiler guarantees that every {@code Outcome} is either
 * a {@link Success} or a {@link Failure}, enabling exhaustive pattern matching:
 *
 * <pre>{@code
 * Outcome<String> result = Outcome.of(() -> fetchData());
 *
 * switch (result) {
 *     case Outcome.Success<String> s -> System.out.println("Got: " + s.value());
 *     case Outcome.Failure<String> f -> System.err.println("Failed: " + f.cause().message());
 * }
 * }</pre>
 *
 * <p>Factory methods:
 * <ul>
 *   <li>{@link #success(Object)} — wraps a value (null is valid)</li>
 *   <li>{@link #failure(Cause)} — wraps an error cause</li>
 *   <li>{@link #of(CheckedSupplier)} — safely captures a computation that may throw</li>
 *   <li>{@link #narrow(Outcome)} — safe covariant cast helper</li>
 * </ul>
 *
 * <p>Transformation and chaining:
 * <ul>
 *   <li>{@link #map(CheckedFunction)} — transforms the success value</li>
 *   <li>{@link #flatMap(CheckedFunction)} — transforms the success value with an Outcome-returning function</li>
 *   <li>{@link #mapCause(CheckedFunction)} — transforms the failure cause</li>
 *   <li>{@link #flatMapCause(CheckedFunction)} — transforms the failure cause with an Outcome-returning function</li>
 *   <li>{@link #filter(CheckedPredicate, Supplier)} — filters the success value by a predicate</li>
 * </ul>
 *
 * <p>Side effects:
 * <ul>
 *   <li>{@link #peek(CheckedConsumer)} — executes an action on the success value</li>
 *   <li>{@link #peekCause(CheckedConsumer)} — executes an action on the failure cause</li>
 *   <li>{@link #tap(CheckedConsumer, CheckedConsumer)} — executes the appropriate action based on state</li>
 * </ul>
 *
 * <p>Recovery:
 * <ul>
 *   <li>{@link #recover(CheckedFunction)} — maps failure cause to a success value</li>
 *   <li>{@link #recoverWith(CheckedFunction)} — maps failure cause to a new Outcome</li>
 *   <li>{@link #orElse(CheckedSupplier)}, {@link #orElse(Outcome)} — provides an alternative Outcome on failure</li>
 * </ul>
 *
 * <p>Terminal operations:
 * <ul>
 *   <li>{@link #fold(Function, Function)} — catamorphism, returns the result of the matching function itself</li>
 *   <li>{@link #causeOption()} — the failure cause as an {@code Option}, without a cast</li>
 * </ul>
 *
 * <p>Value&lt;T&gt; contract (Vavr interop):
 * <ul>
 *   <li>{@link #isEmpty()} — {@code false} for Success, {@code true} for Failure</li>
 *   <li>{@link #isSingleValued()}, {@link #isAsync()}, {@link #isLazy()} — type characteristics</li>
 *   <li>{@link #iterator()} — single-element or empty Vavr iterator</li>
 *   <li>{@link #map(java.util.function.Function)} — standard Function overload of map</li>
 *   <li>{@link #peek(java.util.function.Consumer)} — standard Consumer overload of peek</li>
 * </ul>
 *
 * <p>Type conversions:
 * <ul>
 *   <li>{@link #toEither()} — converts to {@code Either<Cause, T>}</li>
 *   <li>{@link #toTry()} — converts to {@code Try<T>} preserving Cause via CauseException</li>
 *   <li>{@link #toValidation()} — converts to {@code Validation<Cause, T>}</li>
 *   <li>{@link #fromEither(io.vavr.control.Either)} — creates Outcome from Either</li>
 *   <li>{@link #fromTry(io.vavr.control.Try)} — creates Outcome from Try</li>
 *   <li>{@link #fromOption(io.vavr.control.Option, Supplier)} — creates Outcome from Option</li>
 * </ul>
 *
 * <p>The conversions above that take no argument keep the {@link Cause}. The conversions inherited
 * from {@link Value} that take a replacement ({@code toEither(left)}, {@code toTry(supplier)},
 * {@code toValidation(invalid)} and their supplier forms) follow Vavr's contract: on a
 * {@link Failure} they return the replacement and <em>drop the cause</em>. Use {@link #toEither()},
 * {@link #toTry()} and {@link #toValidation()} to keep it.
 *
 * <p>Functions as arguments: operations take the {@code Checked} types nested here, so a lambda may
 * throw a checked exception. A variable of a JDK type is passed as a method reference:
 *
 * <pre>{@code
 * Supplier<Outcome<String>> fallback = () -> Outcome.success("default");
 * Outcome<String> result = Outcome.<String>failure(Cause.of("error")).orElse(fallback::get);
 * // result is Success("default")
 * }</pre>
 *
 * <p>{@code map} and {@code peek} take both, by the overloads inherited from {@link Value}. The
 * functions of {@link #fold(Function, Function)} and the cause suppliers of
 * {@link #filter(CheckedPredicate, Supplier)} and
 * {@link #fromOption(io.vavr.control.Option, Supplier)} are JDK types.
 *
 * <p>Fatal throwables: an exception thrown by a user function is captured as a {@link Failure}, but
 * {@link InterruptedException}, {@link LinkageError}, {@link VirtualMachineError} (for example
 * {@link OutOfMemoryError}) and {@link ThreadDeath} are rethrown to the caller. {@link AsyncOutcome}
 * differs: it captures them as a {@code Failure} too, because it has no caller to rethrow to.
 *
 * <p>Serialization: {@code Success} and {@code Failure} are both {@link java.io.Serializable}. An
 * {@code Outcome} instance can be serialized and deserialized transparently when both the success value type
 * {@code T} and the {@link Cause} implementation are themselves {@code Serializable}. This enables
 * use with distributed caches such as Hazelcast. If {@code T} is not {@code Serializable}, a
 * {@link java.io.NotSerializableException} will be thrown at serialization time.
 *
 * @param <T> the type of the success value
 * @see Cause
 * @see Success
 * @see Failure
 */
public sealed interface Outcome<T> extends Value<T>, Serializable permits Outcome.Success, Outcome.Failure {

    // ---- Factory methods ----

    /**
     * Creates a successful outcome containing the given value.
     *
     * <p>Null is accepted as a valid success value (Vavr convention).
     *
     * <pre>{@code
     * Outcome<String> ok = Outcome.success("hello");
     * assert ok.isSuccess();
     * assert ok.get().equals("hello");
     *
     * // Null is a valid success value
     * Outcome<String> nullOk = Outcome.success(null);
     * assert nullOk.isSuccess();
     * assert nullOk.get() == null;
     * }</pre>
     *
     * @param value the success value, may be null
     * @param <T>   the type of the value
     * @return a {@link Success} containing the value
     */
    static <T> Outcome<T> success(T value) {
        return new Success<>(value);
    }

    /**
     * Creates a failed outcome containing the given cause.
     *
     * <pre>{@code
     * Outcome<String> fail = Outcome.failure(Cause.of("not found"));
     * assert fail.isFailure();
     *
     * Outcome<String> wrapped = Outcome.failure(Cause.of(new IOException("disk full")));
     * assert wrapped.isFailure();
     * }</pre>
     *
     * @param cause the failure cause, must not be null
     * @param <T>   the type of the (absent) success value
     * @return a {@link Failure} containing the cause
     * @throws NullPointerException if {@code cause} is null
     */
    static <T> Outcome<T> failure(Cause cause) {
        Objects.requireNonNull(cause, "cause must not be null");
        return new Failure<>(cause);
    }

    /**
     * Safely captures the result of a computation that may throw.
     *
     * <p>If the supplier completes normally, returns {@link Success} with the result.
     * If the supplier throws a non-fatal throwable, it is captured as a {@link Failure}
     * with {@link Cause#of(Throwable)}. Fatal throwables ({@link InterruptedException},
     * {@link LinkageError}, {@link VirtualMachineError}, {@link ThreadDeath}) are
     * rethrown immediately and never wrapped in a {@code Failure} — consistent with
     * Vavr's {@code Try.of()} semantics.
     *
     * <pre>{@code
     * Outcome<String> ok = Outcome.of(() -> "hello");
     * assert ok.isSuccess();
     *
     * Outcome<String> fail = Outcome.of(() -> { throw new RuntimeException("boom"); });
     * assert fail.isFailure();
     * }</pre>
     *
     * @param supplier the computation to execute, must not be null
     * @param <T>      the type of the result
     * @return a {@link Success} if the supplier completes normally,
     *         or a {@link Failure} if it throws a non-fatal throwable
     * @throws NullPointerException if {@code supplier} is null
     */
    @SuppressWarnings("java:S1181") // Catching Throwable is intentional — fatal ones are rethrown
    static <T> Outcome<T> of(CheckedSupplier<T> supplier) {
        Objects.requireNonNull(supplier, "supplier must not be null");
        try {
            return success(supplier.get());
        } catch (Throwable t) {
            if (isFatal(t)) {
                sneakyThrow(t);
            }
            return failure(Cause.of(t));
        }
    }

    /**
     * Narrows a widened {@code Outcome<? extends T>} to {@code Outcome<T>}.
     *
     * <p>This is a safe covariant cast helper for situations where Java's type
     * inference needs assistance.
     *
     * <pre>{@code
     * Outcome<Number> wide = Outcome.success(42);
     * Outcome<Number> narrow = Outcome.narrow(wide);
     * assert wide == narrow; // identity preserved
     * }</pre>
     *
     * @param outcome the outcome to narrow, must not be null
     * @param <T>     the target type
     * @return the same outcome with a narrowed type
     * @throws NullPointerException if {@code outcome} is null
     */
    @SuppressWarnings("unchecked")
    static <T> Outcome<T> narrow(Outcome<? extends T> outcome) {
        Objects.requireNonNull(outcome, "outcome must not be null");
        return (Outcome<T>) outcome;
    }

    /**
     * Creates an {@code Outcome} from a Vavr {@link Either}.
     *
     * <p>{@code Right(v)} becomes {@code Success(v)}, {@code Left(c)} becomes {@code Failure(c)}.
     *
     * <pre>{@code
     * Either<Cause, String> right = Either.right("hello");
     * Outcome<String> ok = Outcome.fromEither(right);
     * assert ok.get().equals("hello");
     *
     * Either<Cause, String> left = Either.left(Cause.of("error"));
     * Outcome<String> fail = Outcome.fromEither(left);
     * assert fail.isFailure();
     * }</pre>
     *
     * @param either the Either to convert, must not be null
     * @param <T>    the type of the success value
     * @return a {@link Success} for Right, a {@link Failure} for Left
     * @throws NullPointerException if {@code either} is null
     */
    static <T> Outcome<T> fromEither(Either<? extends Cause, ? extends T> either) {
        Objects.requireNonNull(either, "either must not be null");
        if (either.isRight()) {
            return Outcome.success(either.get());
        }
        return Outcome.failure(either.getLeft());
    }

    /**
     * Creates an {@code Outcome} from a Vavr {@link Try}.
     *
     * <p>{@code Try.success(v)} becomes {@code Success(v)}. {@code Try.failure(ex)} becomes
     * {@code Failure} — if the exception is a {@link CauseException}, the original {@link Cause}
     * is unwrapped; otherwise {@link Cause#of(Throwable)} wraps the exception.
     *
     * <pre>{@code
     * Try<String> ok = Try.success("hello");
     * Outcome<String> success = Outcome.fromTry(ok);
     * assert success.get().equals("hello");
     *
     * Try<String> fail = Try.failure(new RuntimeException("boom"));
     * Outcome<String> failure = Outcome.fromTry(fail);
     * assert failure.isFailure();
     * }</pre>
     *
     * @param tryValue the Try to convert, must not be null
     * @param <T>      the type of the success value
     * @return a {@link Success} for Try.success, a {@link Failure} for Try.failure
     * @throws NullPointerException if {@code tryValue} is null
     */
    static <T> Outcome<T> fromTry(Try<? extends T> tryValue) {
        Objects.requireNonNull(tryValue, "tryValue must not be null");
        if (tryValue.isSuccess()) {
            return Outcome.success(tryValue.get());
        }
        return Outcome.failure(Cause.of(tryValue.getCause()));
    }

    /**
     * Creates an {@code Outcome} from a Vavr {@link Option}.
     *
     * <p>{@code Some(v)} becomes {@code Success(v)}. {@code None} becomes
     * {@code Failure(causeSupplier.get())}.
     *
     * <pre>{@code
     * Option<String> some = Option.some("hello");
     * Outcome<String> ok = Outcome.fromOption(some, () -> Cause.of("missing"));
     * assert ok.get().equals("hello");
     *
     * Option<String> none = Option.none();
     * Outcome<String> fail = Outcome.fromOption(none, () -> Cause.of("missing"));
     * assert fail.isFailure();
     * }</pre>
     *
     * @param option        the Option to convert, must not be null
     * @param causeSupplier supplies the cause for None, must not be null
     * @param <T>           the type of the success value
     * @return a {@link Success} for Some, a {@link Failure} for None
     * @throws NullPointerException if {@code option} or {@code causeSupplier} is null
     */
    static <T> Outcome<T> fromOption(Option<? extends T> option, Supplier<? extends Cause> causeSupplier) {
        Objects.requireNonNull(option, "option must not be null");
        Objects.requireNonNull(causeSupplier, "causeSupplier must not be null");
        if (option.isDefined()) {
            return Outcome.success(option.get());
        }
        return Outcome.failure(causeSupplier.get());
    }

    // ---- Core operations ----

    /**
     * Transforms the success value using the given mapper function.
     *
     * <p>If this is a {@link Success}, applies {@code mapper} to the value and wraps the result
     * in a new {@link Success}. If this is a {@link Failure}, the mapper is not invoked and the
     * original failure is returned unchanged (zero allocation).
     *
     * <p>If the mapper throws a non-fatal exception, it is captured as a {@link Failure}.
     * Fatal throwables ({@link InterruptedException}, {@link LinkageError},
     * {@link VirtualMachineError}, {@link ThreadDeath}) are rethrown.
     *
     * <pre>{@code
     * Outcome<String> ok = Outcome.success("hello");
     * Outcome<Integer> mapped = ok.map(String::length);
     * assert mapped.get() == 5;
     *
     * Outcome<String> fail = Outcome.failure(Cause.of("error"));
     * Outcome<Integer> stillFail = fail.map(String::length); // mapper not invoked
     * assert stillFail.isFailure();
     * }</pre>
     *
     * @param mapper the function to apply to the success value, must not be null
     * @param <U>    the type of the mapped value
     * @return a new {@link Success} with the mapped value, or the original {@link Failure}
     * @throws NullPointerException if {@code mapper} is null
     */
    <U> Outcome<U> map(CheckedFunction<? super T, ? extends U> mapper);

    /**
     * Transforms the success value using a mapper that returns an {@code Outcome}.
     *
     * <p>If this is a {@link Success}, applies {@code mapper} to the value and returns
     * the resulting {@code Outcome} directly (no double wrapping). If this is a {@link Failure},
     * the mapper is not invoked and the original failure is returned unchanged.
     *
     * <p>If the mapper throws a non-fatal exception, it is captured as a {@link Failure}.
     * Fatal throwables are rethrown.
     *
     * <pre>{@code
     * Outcome<String> ok = Outcome.success("42");
     * Outcome<Integer> parsed = ok.flatMap(s -> Outcome.of(() -> Integer.parseInt(s)));
     * assert parsed.get() == 42;
     *
     * Outcome<String> fail = Outcome.failure(Cause.of("error"));
     * Outcome<Integer> stillFail = fail.flatMap(s -> Outcome.success(s.length()));
     * assert stillFail.isFailure();
     * }</pre>
     *
     * @param mapper the function to apply to the success value, must not be null
     * @param <U>    the type of the resulting outcome's value
     * @return the {@code Outcome} returned by the mapper, or the original {@link Failure}
     * @throws NullPointerException if {@code mapper} is null
     */
    <U> Outcome<U> flatMap(CheckedFunction<? super T, ? extends Outcome<? extends U>> mapper);

    /**
     * Transforms the failure cause using the given mapper function.
     *
     * <p>If this is a {@link Failure}, applies {@code mapper} to the cause and wraps the result
     * in a new {@link Failure}. If this is a {@link Success}, the mapper is not invoked and
     * the original success is returned unchanged.
     *
     * <p>If the mapper throws a non-fatal exception, the new exception replaces the original cause:
     * the result is {@code Failure(Cause.of(thrown))}. Translating a cause is the purpose of this
     * operation, so the original is not kept. Fatal throwables are rethrown.
     *
     * <pre>{@code
     * Outcome<String> fail = Outcome.failure(Cause.of("not found"));
     * Outcome<String> mapped = fail.mapCause(c -> Cause.of("wrapped: " + c.message()));
     * assert ((Outcome.Failure<String>) mapped).cause().message().equals("wrapped: not found");
     *
     * Outcome<String> ok = Outcome.success("hello");
     * Outcome<String> stillOk = ok.mapCause(c -> Cause.of("ignored"));
     * assert stillOk.get().equals("hello");
     * }</pre>
     *
     * @param mapper the function to apply to the failure cause, must not be null
     * @return a new {@link Failure} with the mapped cause, or the original {@link Success}
     * @throws NullPointerException if {@code mapper} is null
     */
    Outcome<T> mapCause(CheckedFunction<? super Cause, ? extends Cause> mapper);

    /**
     * Transforms the failure cause using a mapper that returns an {@code Outcome}.
     *
     * <p>If this is a {@link Failure}, applies {@code mapper} to the cause and returns
     * the resulting {@code Outcome} directly. If this is a {@link Success}, the mapper
     * is not invoked and the original success is returned unchanged.
     *
     * <p>If the mapper throws a non-fatal exception, the new exception replaces the original cause:
     * the result is {@code Failure(Cause.of(thrown))}. Translating a cause is the purpose of this
     * operation, so the original is not kept. Fatal throwables are rethrown.
     *
     * <pre>{@code
     * Outcome<String> fail = Outcome.failure(Cause.of("not found"));
     * Outcome<String> recovered = fail.flatMapCause(c -> Outcome.success("default"));
     * assert recovered.get().equals("default");
     *
     * Outcome<String> ok = Outcome.success("hello");
     * Outcome<String> stillOk = ok.flatMapCause(c -> Outcome.success("ignored"));
     * assert stillOk.get().equals("hello");
     * }</pre>
     *
     * @param mapper the function to apply to the failure cause, must not be null
     * @return the {@code Outcome} returned by the mapper, or the original {@link Success}
     * @throws NullPointerException if {@code mapper} is null
     */
    Outcome<T> flatMapCause(CheckedFunction<? super Cause, ? extends Outcome<? extends T>> mapper);

    /**
     * Filters the success value using the given predicate.
     *
     * <p>If this is a {@link Success} and the predicate returns {@code true}, returns this
     * outcome unchanged. If the predicate returns {@code false}, returns a {@link Failure}
     * with the cause from {@code causeSupplier}. If this is a {@link Failure}, the predicate
     * is not invoked and the original failure is returned unchanged.
     *
     * <p>If the predicate throws a non-fatal exception, it is captured as a {@link Failure}.
     * Fatal throwables are rethrown.
     *
     * <pre>{@code
     * Outcome<Integer> ok = Outcome.success(42);
     * Outcome<Integer> filtered = ok.filter(v -> v > 0, () -> Cause.of("must be positive"));
     * assert filtered.get() == 42;
     *
     * Outcome<Integer> rejected = ok.filter(v -> v > 100, () -> Cause.of("too small"));
     * assert rejected.isFailure();
     * }</pre>
     *
     * @param predicate    the predicate to test the success value, must not be null
     * @param causeSupplier supplies the cause if the predicate fails, must not be null
     * @return this outcome if predicate passes, a {@link Failure} if it fails, or the original {@link Failure}
     * @throws NullPointerException if {@code predicate} or {@code causeSupplier} is null
     */
    Outcome<T> filter(CheckedPredicate<? super T> predicate, Supplier<? extends Cause> causeSupplier);

    // ---- Side effects ----

    /**
     * Executes the given action with the success value if this is a {@link Success},
     * returning the same outcome instance unchanged. Does nothing on {@link Failure}.
     *
     * <p>If the action throws a non-fatal exception, it is captured as a {@link Failure}.
     * Fatal throwables are rethrown.
     *
     * <pre>{@code
     * Outcome<String> ok = Outcome.success("hello");
     * ok.peek(v -> System.out.println("Got: " + v)); // prints "Got: hello"
     *
     * Outcome<String> fail = Outcome.failure(Cause.of("error"));
     * fail.peek(v -> System.out.println("Got: " + v)); // does nothing
     * }</pre>
     *
     * @param action the action to execute with the success value, must not be null
     * @return this outcome unchanged, or a new {@link Failure} if the action throws
     * @throws NullPointerException if {@code action} is null
     */
    Outcome<T> peek(CheckedConsumer<? super T> action);

    /**
     * Executes the given action with the failure cause if this is a {@link Failure},
     * returning the same outcome instance unchanged. Does nothing on {@link Success}.
     *
     * <p>If the action throws a non-fatal exception, the original cause is kept: the result is
     * {@code Failure(Cause.all(originalCause, Cause.of(thrown)))}, original first.
     * Fatal throwables are rethrown.
     *
     * <pre>{@code
     * Outcome<String> fail = Outcome.failure(Cause.of("error"));
     * fail.peekCause(c -> System.err.println("Failed: " + c.message())); // prints "Failed: error"
     *
     * Outcome<String> both = fail.peekCause(c -> { throw new IOException("log full"); });
     * // both is Failure(CompositeCause["error", "log full"])
     *
     * Outcome<String> ok = Outcome.success("hello");
     * ok.peekCause(c -> System.err.println("Failed: " + c.message())); // does nothing
     * }</pre>
     *
     * @param action the action to execute with the failure cause, must not be null
     * @return this outcome unchanged, or a new {@link Failure} if the action throws
     * @throws NullPointerException if {@code action} is null
     */
    Outcome<T> peekCause(CheckedConsumer<? super Cause> action);

    /**
     * Executes the appropriate action based on success/failure state,
     * returning the same outcome instance unchanged.
     *
     * <p>If {@code successAction} throws a non-fatal exception, it is captured as a {@link Failure}.
     * If {@code failureAction} throws one, the original cause is kept: the result is
     * {@code Failure(Cause.all(originalCause, Cause.of(thrown)))}, original first.
     * Fatal throwables are rethrown.
     *
     * <pre>{@code
     * Outcome<String> ok = Outcome.success("hello");
     * ok.tap(
     *     v -> System.out.println("Got: " + v),
     *     c -> System.err.println("Failed: " + c.message())
     * ); // prints "Got: hello"
     *
     * Outcome<String> fail = Outcome.failure(Cause.of("error"));
     * fail.tap(
     *     v -> System.out.println("Got: " + v),
     *     c -> System.err.println("Failed: " + c.message())
     * ); // prints "Failed: error"
     * }</pre>
     *
     * @param successAction the action to execute on success, must not be null
     * @param failureAction the action to execute on failure, must not be null
     * @return this outcome unchanged, or a new {@link Failure} if the action throws
     * @throws NullPointerException if {@code successAction} or {@code failureAction} is null
     */
    Outcome<T> tap(CheckedConsumer<? super T> successAction, CheckedConsumer<? super Cause> failureAction);

    // ---- Recovery ----

    /**
     * Recovers from a failure by applying the mapper to the cause and wrapping the result
     * in a {@link Success}. If this is a {@link Success}, returns it unchanged.
     *
     * <p>If the mapper throws a non-fatal exception, the new exception replaces the original cause:
     * the result is {@code Failure(Cause.of(thrown))}. Translating a cause is the purpose of this
     * operation, so the original is not kept. Fatal throwables are rethrown.
     *
     * <pre>{@code
     * Outcome<String> fail = Outcome.failure(Cause.of("not found"));
     * Outcome<String> recovered = fail.recover(c -> "default");
     * assert recovered.get().equals("default");
     *
     * Outcome<String> ok = Outcome.success("hello");
     * Outcome<String> stillOk = ok.recover(c -> "ignored");
     * assert stillOk.get().equals("hello");
     * }</pre>
     *
     * @param mapper the function to apply to the failure cause, must not be null
     * @return a {@link Success} with the mapped value, or the original {@link Success}
     * @throws NullPointerException if {@code mapper} is null
     */
    Outcome<T> recover(CheckedFunction<? super Cause, ? extends T> mapper);

    /**
     * Recovers from a failure by applying the mapper to the cause and returning the
     * resulting {@code Outcome}. If this is a {@link Success}, returns it unchanged.
     *
     * <p>If the mapper throws a non-fatal exception, the new exception replaces the original cause:
     * the result is {@code Failure(Cause.of(thrown))}. Translating a cause is the purpose of this
     * operation, so the original is not kept. Fatal throwables are rethrown.
     *
     * <pre>{@code
     * Outcome<String> fail = Outcome.failure(Cause.of("not found"));
     * Outcome<String> recovered = fail.recoverWith(c -> Outcome.success("default"));
     * assert recovered.get().equals("default");
     *
     * Outcome<String> ok = Outcome.success("hello");
     * Outcome<String> stillOk = ok.recoverWith(c -> Outcome.success("ignored"));
     * assert stillOk.get().equals("hello");
     * }</pre>
     *
     * @param mapper the function to apply to the failure cause, must not be null
     * @return the {@code Outcome} returned by the mapper, or the original {@link Success}
     * @throws NullPointerException if {@code mapper} is null
     */
    Outcome<T> recoverWith(CheckedFunction<? super Cause, ? extends Outcome<? extends T>> mapper);

    /**
     * Returns an alternative outcome from the supplier if this is a {@link Failure}.
     * If this is a {@link Success}, returns it unchanged.
     *
     * <p>If the supplier throws a non-fatal exception, the new exception replaces the original cause:
     * the result is {@code Failure(Cause.of(thrown))}. Translating a cause is the purpose of this
     * operation, so the original is not kept. Fatal throwables are rethrown.
     *
     * <pre>{@code
     * Outcome<String> fail = Outcome.failure(Cause.of("not found"));
     * Outcome<String> alt = fail.orElse(() -> Outcome.success("fallback"));
     * assert alt.get().equals("fallback");
     *
     * Outcome<String> ok = Outcome.success("hello");
     * Outcome<String> stillOk = ok.orElse(() -> Outcome.success("ignored"));
     * assert stillOk.get().equals("hello");
     * }</pre>
     *
     * @param supplier the supplier of an alternative outcome, must not be null
     * @return the {@code Outcome} from the supplier, or the original {@link Success}
     * @throws NullPointerException if {@code supplier} is null
     */
    Outcome<T> orElse(CheckedSupplier<? extends Outcome<? extends T>> supplier);

    /**
     * Returns the given alternative outcome if this is a {@link Failure}.
     * If this is a {@link Success}, returns it unchanged.
     *
     * <p>Use this form when the alternative already exists; use {@link #orElse(CheckedSupplier)}
     * when producing it costs something.
     *
     * <pre>{@code
     * Outcome<String> fallback = Outcome.success("fallback");
     *
     * Outcome<String> fail = Outcome.failure(Cause.of("not found"));
     * assert fail.orElse(fallback).get().equals("fallback");
     *
     * Outcome<String> ok = Outcome.success("hello");
     * assert ok.orElse(fallback).get().equals("hello");
     * }</pre>
     *
     * @param other the alternative outcome, must not be null
     * @return {@code other}, or the original {@link Success}
     * @throws NullPointerException if {@code other} is null
     */
    Outcome<T> orElse(Outcome<? extends T> other);

    // ---- Terminal operations ----

    /**
     * Applies the function that matches the state and returns its result (catamorphism).
     *
     * <p>On {@link Success}, applies {@code onSuccess} to the value. On {@link Failure}, applies
     * {@code onFailure} to the cause. The result is the value itself, not wrapped in an
     * {@code Outcome}.
     *
     * <p>{@code fold} leaves the {@code Outcome} world, so nothing is captured: an exception thrown
     * by either function propagates to the caller unchanged. Use {@link #map(CheckedFunction)} and
     * {@link #recover(CheckedFunction)} to keep exceptions captured.
     *
     * <pre>{@code
     * Outcome<String> ok = Outcome.success("hello");
     * int length = ok.fold(c -> -1, String::length);
     * assert length == 5;
     *
     * Outcome<String> fail = Outcome.failure(Cause.of("error"));
     * String text = fail.fold(c -> "failed: " + c.message(), v -> v);
     * assert text.equals("failed: error");
     * }</pre>
     *
     * @param onFailure the function to apply to the cause on failure, must not be null
     * @param onSuccess the function to apply to the value on success, must not be null
     * @param <R>       the type of the result
     * @return the result of the applied function, may be null
     * @throws NullPointerException if {@code onFailure} or {@code onSuccess} is null
     */
    <R> R fold(Function<? super Cause, ? extends R> onFailure, Function<? super T, ? extends R> onSuccess);

    // ---- State inspection ----

    /**
     * Returns {@code true} if this outcome is a {@link Success}.
     *
     * @return {@code true} for success, {@code false} for failure
     *
     * <pre>{@code
     * Outcome<String> ok = Outcome.success("hello");
     * // ok.isSuccess() == true
     *
     * Outcome<String> fail = Outcome.failure(Cause.of("error"));
     * // fail.isSuccess() == false
     * }</pre>
     */
    boolean isSuccess();

    /**
     * Returns {@code true} if this outcome is a {@link Failure}.
     *
     * @return {@code true} for failure, {@code false} for success
     *
     * <pre>{@code
     * Outcome<String> ok = Outcome.success("hello");
     * // ok.isFailure() == false
     *
     * Outcome<String> fail = Outcome.failure(Cause.of("error"));
     * // fail.isFailure() == true
     * }</pre>
     */
    boolean isFailure();

    // ---- Value access ----

    /**
     * Returns the success value if this is a {@link Success},
     * or throws {@link NoSuchElementException} if this is a {@link Failure}.
     *
     * <pre>{@code
     * Outcome<String> ok = Outcome.success("hello");
     * assert ok.get().equals("hello");
     *
     * Outcome<String> fail = Outcome.failure(Cause.of("error"));
     * fail.get(); // throws NoSuchElementException
     * }</pre>
     *
     * @return the success value (may be null)
     * @throws NoSuchElementException if this is a {@link Failure}
     */
    T get();

    /**
     * Returns the failure cause as an {@link Option}: {@code Some(cause)} for a {@link Failure},
     * {@code None} for a {@link Success}.
     *
     * <p>Gives access to the cause without a cast to {@link Failure}.
     *
     * <pre>{@code
     * Outcome<String> fail = Outcome.failure(Cause.of("not found"));
     * String message = fail.causeOption().map(Cause::message).getOrElse("no error");
     * assert message.equals("not found");
     *
     * Outcome<String> ok = Outcome.success("hello");
     * assert ok.causeOption().isEmpty();
     * }</pre>
     *
     * @return {@code Some(cause)} for a failure, {@code None} for a success
     */
    default Option<Cause> causeOption() {
        return this instanceof Failure<T> failure ? Option.some(failure.cause()) : Option.none();
    }

    // ---- Conversions ----

    /**
     * Converts this {@code Outcome} to a Vavr {@link Either}.
     *
     * <p>{@code Success(v)} becomes {@code Right(v)}, {@code Failure(c)} becomes {@code Left(c)}.
     *
     * <pre>{@code
     * Outcome<String> ok = Outcome.success("hello");
     * Either<Cause, String> right = ok.toEither();
     * assert right.isRight();
     *
     * Outcome<String> fail = Outcome.failure(Cause.of("error"));
     * Either<Cause, String> left = fail.toEither();
     * assert left.isLeft();
     * }</pre>
     *
     * @return {@code Right(value)} for Success, {@code Left(cause)} for Failure
     */
    Either<Cause, T> toEither();

    /**
     * Converts this {@code Outcome} to a Vavr {@link Try}.
     *
     * <p>{@code Success(v)} becomes {@code Try.success(v)}. {@code Failure(c)} becomes
     * {@code Try.failure(new CauseException(c))}, preserving the original {@link Cause}
     * for lossless round-trip via {@link #fromTry(Try)}.
     *
     * <p>This overrides Value&lt;T&gt;'s default {@code toTry()} which would lose the Cause.
     *
     * <pre>{@code
     * Outcome<String> ok = Outcome.success("hello");
     * Try<String> tryOk = ok.toTry();
     * assert tryOk.isSuccess();
     *
     * Outcome<String> fail = Outcome.failure(Cause.of("error"));
     * Try<String> tryFail = fail.toTry();
     * assert tryFail.isFailure();
     * }</pre>
     *
     * @return {@code Try.success(value)} for Success, {@code Try.failure(CauseException)} for Failure
     */
    @Override
    Try<T> toTry();

    /**
     * Converts this {@code Outcome} to a Vavr {@link Validation}.
     *
     * <p>{@code Success(v)} becomes {@code Valid(v)}, {@code Failure(c)} becomes {@code Invalid(c)}.
     *
     * <pre>{@code
     * Outcome<String> ok = Outcome.success("hello");
     * Validation<Cause, String> valid = ok.toValidation();
     * assert valid.isValid();
     *
     * Outcome<String> fail = Outcome.failure(Cause.of("error"));
     * Validation<Cause, String> invalid = fail.toValidation();
     * assert invalid.getError().message().equals("error");
     * }</pre>
     *
     * @return {@code Valid(value)} for Success, {@code Invalid(cause)} for Failure
     */
    Validation<Cause, T> toValidation();

    /**
     * Lifts this {@code Outcome<T>} into an already-completed {@code AsyncOutcome<T>}.
     *
     * <p>{@code Success(v)} lifts to an already-completed {@code AsyncOutcome} containing
     * {@code Success(v)}. {@code Failure(c)} lifts to an already-completed {@code AsyncOutcome}
     * containing {@code Failure(c)}.
     *
     * <pre>{@code
     * Outcome<String> ok = Outcome.success("hello");
     * AsyncOutcome<String> async = ok.toAsync();
     * assert async.join().equals(Outcome.success("hello"));
     *
     * Outcome<String> fail = Outcome.failure(Cause.of("error"));
     * AsyncOutcome<String> asyncFail = fail.toAsync();
     * assert asyncFail.join().isFailure();
     * }</pre>
     *
     * @return an already-completed {@code AsyncOutcome} containing this outcome
     */
    AsyncOutcome<T> toAsync();

    /**
     * Lifts this {@code Outcome<T>} into an {@code AsyncOutcome<T>} that completes on
     * the given executor.
     *
     * <p>The outcome is produced on the specified executor thread. This is useful for
     * integrating sync results into an async pipeline with a specific threading context.
     * If the executor rejects the task, nothing is thrown here: the result is
     * {@code Failure(Cause.of(rejection))}.
     *
     * <pre>{@code
     * Executor pool = Executors.newFixedThreadPool(4);
     * Outcome<String> ok = Outcome.success("hello");
     * AsyncOutcome<String> async = ok.toAsync(pool);
     * assert async.join().equals(Outcome.success("hello"));
     * }</pre>
     *
     * @param executor the executor on which the outcome is produced, must not be null
     * @return an {@code AsyncOutcome} that completes on the given executor
     * @throws NullPointerException if {@code executor} is null
     */
    AsyncOutcome<T> toAsync(Executor executor);

    // ---- Static combinators ----

    /**
     * Combines two {@code Outcome}s into a {@code Tuple2}, fail-fast on the first Failure.
     *
     * <pre>{@code
     * Outcome<Tuple2<String, Integer>> both = Outcome.zip(
     *     Outcome.success("hello"), Outcome.success(42));
     * // Success(Tuple2("hello", 42))
     *
     * Outcome<Tuple2<String, Integer>> fail = Outcome.zip(
     *     Outcome.failure(Cause.of("bad")), Outcome.success(42));
     * // Failure("bad") — fail-fast, o2 not evaluated further
     * }</pre>
     *
     * @param o1   the first outcome, must not be null
     * @param o2   the second outcome, must not be null
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @return {@code Success(Tuple2(v1, v2))} if both succeed, or the first {@code Failure}
     */
    static <T1, T2> Outcome<Tuple2<T1, T2>> zip(Outcome<? extends T1> o1, Outcome<? extends T2> o2) {
        Objects.requireNonNull(o1, "o1 must not be null");
        Objects.requireNonNull(o2, "o2 must not be null");
        if (o1.isFailure()) return failure(((Failure<?>) o1).cause());
        if (o2.isFailure()) return failure(((Failure<?>) o2).cause());
        return success(Tuple.of(((Success<? extends T1>) o1).value(), ((Success<? extends T2>) o2).value()));
    }

    /**
     * Combines three {@code Outcome}s into a {@code Tuple3}, fail-fast on the first Failure.
     *
     * @param o1   the first outcome, must not be null
     * @param o2   the second outcome, must not be null
     * @param o3   the third outcome, must not be null
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @return {@code Success(Tuple3(v1, v2, v3))} if all succeed, or the first {@code Failure}
     */
    static <T1, T2, T3> Outcome<Tuple3<T1, T2, T3>> zip(
            Outcome<? extends T1> o1, Outcome<? extends T2> o2, Outcome<? extends T3> o3) {
        Objects.requireNonNull(o1, "o1 must not be null");
        Objects.requireNonNull(o2, "o2 must not be null");
        Objects.requireNonNull(o3, "o3 must not be null");
        if (o1.isFailure()) return failure(((Failure<?>) o1).cause());
        if (o2.isFailure()) return failure(((Failure<?>) o2).cause());
        if (o3.isFailure()) return failure(((Failure<?>) o3).cause());
        return success(Tuple.of(
            ((Success<? extends T1>) o1).value(),
            ((Success<? extends T2>) o2).value(),
            ((Success<? extends T3>) o3).value()
        ));
    }

    /**
     * Combines four {@code Outcome}s into a {@code Tuple4}, fail-fast on the first Failure.
     *
     * @param o1   the first outcome, must not be null
     * @param o2   the second outcome, must not be null
     * @param o3   the third outcome, must not be null
     * @param o4   the fourth outcome, must not be null
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @param <T4> the type of the fourth value
     * @return {@code Success(Tuple4(v1..v4))} if all succeed, or the first {@code Failure}
     *
     * <pre>{@code
     * Outcome<Tuple4<String, Integer, Boolean, Double>> quad = Outcome.zip(
     *     Outcome.success("a"), Outcome.success(1),
     *     Outcome.success(true), Outcome.success(3.14));
     * // quad is Success(Tuple4("a", 1, true, 3.14))
     * }</pre>
     */
    static <T1, T2, T3, T4> Outcome<Tuple4<T1, T2, T3, T4>> zip(
            Outcome<? extends T1> o1, Outcome<? extends T2> o2, Outcome<? extends T3> o3, Outcome<? extends T4> o4) {
        Objects.requireNonNull(o1, "o1 must not be null");
        Objects.requireNonNull(o2, "o2 must not be null");
        Objects.requireNonNull(o3, "o3 must not be null");
        Objects.requireNonNull(o4, "o4 must not be null");
        if (o1.isFailure()) return failure(((Failure<?>) o1).cause());
        if (o2.isFailure()) return failure(((Failure<?>) o2).cause());
        if (o3.isFailure()) return failure(((Failure<?>) o3).cause());
        if (o4.isFailure()) return failure(((Failure<?>) o4).cause());
        return success(Tuple.of(
            ((Success<? extends T1>) o1).value(),
            ((Success<? extends T2>) o2).value(),
            ((Success<? extends T3>) o3).value(),
            ((Success<? extends T4>) o4).value()
        ));
    }

    /**
     * Combines five {@code Outcome}s into a {@code Tuple5}, fail-fast on the first Failure.
     *
     * @param o1   the first outcome, must not be null
     * @param o2   the second outcome, must not be null
     * @param o3   the third outcome, must not be null
     * @param o4   the fourth outcome, must not be null
     * @param o5   the fifth outcome, must not be null
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @param <T4> the type of the fourth value
     * @param <T5> the type of the fifth value
     * @return {@code Success(Tuple5(v1..v5))} if all succeed, or the first {@code Failure}
     *
     * <pre>{@code
     * Outcome<Tuple5<String, String, String, String, String>> five = Outcome.zip(
     *     Outcome.success("a"), Outcome.success("b"), Outcome.success("c"),
     *     Outcome.success("d"), Outcome.success("e"));
     * // five is Success(Tuple5("a", "b", "c", "d", "e"))
     * }</pre>
     */
    static <T1, T2, T3, T4, T5> Outcome<Tuple5<T1, T2, T3, T4, T5>> zip(
            Outcome<? extends T1> o1, Outcome<? extends T2> o2, Outcome<? extends T3> o3,
            Outcome<? extends T4> o4, Outcome<? extends T5> o5) {
        Objects.requireNonNull(o1, "o1 must not be null");
        Objects.requireNonNull(o2, "o2 must not be null");
        Objects.requireNonNull(o3, "o3 must not be null");
        Objects.requireNonNull(o4, "o4 must not be null");
        Objects.requireNonNull(o5, "o5 must not be null");
        if (o1.isFailure()) return failure(((Failure<?>) o1).cause());
        if (o2.isFailure()) return failure(((Failure<?>) o2).cause());
        if (o3.isFailure()) return failure(((Failure<?>) o3).cause());
        if (o4.isFailure()) return failure(((Failure<?>) o4).cause());
        if (o5.isFailure()) return failure(((Failure<?>) o5).cause());
        return success(Tuple.of(
            ((Success<? extends T1>) o1).value(),
            ((Success<? extends T2>) o2).value(),
            ((Success<? extends T3>) o3).value(),
            ((Success<? extends T4>) o4).value(),
            ((Success<? extends T5>) o5).value()
        ));
    }

    /**
     * Combines six {@code Outcome}s into a {@code Tuple6}, fail-fast on the first Failure.
     *
     * @param o1   the first outcome, must not be null
     * @param o2   the second outcome, must not be null
     * @param o3   the third outcome, must not be null
     * @param o4   the fourth outcome, must not be null
     * @param o5   the fifth outcome, must not be null
     * @param o6   the sixth outcome, must not be null
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @param <T4> the type of the fourth value
     * @param <T5> the type of the fifth value
     * @param <T6> the type of the sixth value
     * @return {@code Success(Tuple6(v1..v6))} if all succeed, or the first {@code Failure}
     *
     * <pre>{@code
     * Outcome<Tuple6<String, String, String, String, String, String>> six = Outcome.zip(
     *     Outcome.success("a"), Outcome.success("b"), Outcome.success("c"),
     *     Outcome.success("d"), Outcome.success("e"), Outcome.success("f"));
     * // six is Success(Tuple6("a", "b", "c", "d", "e", "f"))
     * }</pre>
     */
    static <T1, T2, T3, T4, T5, T6> Outcome<Tuple6<T1, T2, T3, T4, T5, T6>> zip(
            Outcome<? extends T1> o1, Outcome<? extends T2> o2, Outcome<? extends T3> o3,
            Outcome<? extends T4> o4, Outcome<? extends T5> o5, Outcome<? extends T6> o6) {
        Objects.requireNonNull(o1, "o1 must not be null");
        Objects.requireNonNull(o2, "o2 must not be null");
        Objects.requireNonNull(o3, "o3 must not be null");
        Objects.requireNonNull(o4, "o4 must not be null");
        Objects.requireNonNull(o5, "o5 must not be null");
        Objects.requireNonNull(o6, "o6 must not be null");
        if (o1.isFailure()) return failure(((Failure<?>) o1).cause());
        if (o2.isFailure()) return failure(((Failure<?>) o2).cause());
        if (o3.isFailure()) return failure(((Failure<?>) o3).cause());
        if (o4.isFailure()) return failure(((Failure<?>) o4).cause());
        if (o5.isFailure()) return failure(((Failure<?>) o5).cause());
        if (o6.isFailure()) return failure(((Failure<?>) o6).cause());
        return success(Tuple.of(
            ((Success<? extends T1>) o1).value(),
            ((Success<? extends T2>) o2).value(),
            ((Success<? extends T3>) o3).value(),
            ((Success<? extends T4>) o4).value(),
            ((Success<? extends T5>) o5).value(),
            ((Success<? extends T6>) o6).value()
        ));
    }

    /**
     * Combines seven {@code Outcome}s into a {@code Tuple7}, fail-fast on the first Failure.
     *
     * @param o1   the first outcome, must not be null
     * @param o2   the second outcome, must not be null
     * @param o3   the third outcome, must not be null
     * @param o4   the fourth outcome, must not be null
     * @param o5   the fifth outcome, must not be null
     * @param o6   the sixth outcome, must not be null
     * @param o7   the seventh outcome, must not be null
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @param <T4> the type of the fourth value
     * @param <T5> the type of the fifth value
     * @param <T6> the type of the sixth value
     * @param <T7> the type of the seventh value
     * @return {@code Success(Tuple7(v1..v7))} if all succeed, or the first {@code Failure}
     *
     * <pre>{@code
     * Outcome<Tuple7<String, String, String, String, String, String, String>> seven =
     *     Outcome.zip(
     *         Outcome.success("a"), Outcome.success("b"), Outcome.success("c"),
     *         Outcome.success("d"), Outcome.success("e"), Outcome.success("f"),
     *         Outcome.success("g"));
     * // seven is Success(Tuple7("a", "b", "c", "d", "e", "f", "g"))
     * }</pre>
     */
    static <T1, T2, T3, T4, T5, T6, T7> Outcome<Tuple7<T1, T2, T3, T4, T5, T6, T7>> zip(
            Outcome<? extends T1> o1, Outcome<? extends T2> o2, Outcome<? extends T3> o3, Outcome<? extends T4> o4,
            Outcome<? extends T5> o5, Outcome<? extends T6> o6, Outcome<? extends T7> o7) {
        Objects.requireNonNull(o1, "o1 must not be null");
        Objects.requireNonNull(o2, "o2 must not be null");
        Objects.requireNonNull(o3, "o3 must not be null");
        Objects.requireNonNull(o4, "o4 must not be null");
        Objects.requireNonNull(o5, "o5 must not be null");
        Objects.requireNonNull(o6, "o6 must not be null");
        Objects.requireNonNull(o7, "o7 must not be null");
        if (o1.isFailure()) return failure(((Failure<?>) o1).cause());
        if (o2.isFailure()) return failure(((Failure<?>) o2).cause());
        if (o3.isFailure()) return failure(((Failure<?>) o3).cause());
        if (o4.isFailure()) return failure(((Failure<?>) o4).cause());
        if (o5.isFailure()) return failure(((Failure<?>) o5).cause());
        if (o6.isFailure()) return failure(((Failure<?>) o6).cause());
        if (o7.isFailure()) return failure(((Failure<?>) o7).cause());
        return success(Tuple.of(
            ((Success<? extends T1>) o1).value(),
            ((Success<? extends T2>) o2).value(),
            ((Success<? extends T3>) o3).value(),
            ((Success<? extends T4>) o4).value(),
            ((Success<? extends T5>) o5).value(),
            ((Success<? extends T6>) o6).value(),
            ((Success<? extends T7>) o7).value()
        ));
    }

    /**
     * Combines eight {@code Outcome}s into a {@code Tuple8}, fail-fast on the first Failure.
     *
     * @param o1   the first outcome, must not be null
     * @param o2   the second outcome, must not be null
     * @param o3   the third outcome, must not be null
     * @param o4   the fourth outcome, must not be null
     * @param o5   the fifth outcome, must not be null
     * @param o6   the sixth outcome, must not be null
     * @param o7   the seventh outcome, must not be null
     * @param o8   the eighth outcome, must not be null
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @param <T4> the type of the fourth value
     * @param <T5> the type of the fifth value
     * @param <T6> the type of the sixth value
     * @param <T7> the type of the seventh value
     * @param <T8> the type of the eighth value
     * @return {@code Success(Tuple8(v1..v8))} if all succeed, or the first {@code Failure}
     *
     * <pre>{@code
     * Outcome<Tuple8<String, String, String, String, String, String, String, String>> eight =
     *     Outcome.zip(
     *         Outcome.success("a"), Outcome.success("b"), Outcome.success("c"),
     *         Outcome.success("d"), Outcome.success("e"), Outcome.success("f"),
     *         Outcome.success("g"), Outcome.success("h"));
     * // eight is Success(Tuple8("a", "b", "c", "d", "e", "f", "g", "h"))
     * }</pre>
     */
    static <T1, T2, T3, T4, T5, T6, T7, T8> Outcome<Tuple8<T1, T2, T3, T4, T5, T6, T7, T8>> zip(
            Outcome<? extends T1> o1, Outcome<? extends T2> o2, Outcome<? extends T3> o3, Outcome<? extends T4> o4,
            Outcome<? extends T5> o5, Outcome<? extends T6> o6, Outcome<? extends T7> o7, Outcome<? extends T8> o8) {
        Objects.requireNonNull(o1, "o1 must not be null");
        Objects.requireNonNull(o2, "o2 must not be null");
        Objects.requireNonNull(o3, "o3 must not be null");
        Objects.requireNonNull(o4, "o4 must not be null");
        Objects.requireNonNull(o5, "o5 must not be null");
        Objects.requireNonNull(o6, "o6 must not be null");
        Objects.requireNonNull(o7, "o7 must not be null");
        Objects.requireNonNull(o8, "o8 must not be null");
        if (o1.isFailure()) return failure(((Failure<?>) o1).cause());
        if (o2.isFailure()) return failure(((Failure<?>) o2).cause());
        if (o3.isFailure()) return failure(((Failure<?>) o3).cause());
        if (o4.isFailure()) return failure(((Failure<?>) o4).cause());
        if (o5.isFailure()) return failure(((Failure<?>) o5).cause());
        if (o6.isFailure()) return failure(((Failure<?>) o6).cause());
        if (o7.isFailure()) return failure(((Failure<?>) o7).cause());
        if (o8.isFailure()) return failure(((Failure<?>) o8).cause());
        return success(Tuple.of(
            ((Success<? extends T1>) o1).value(),
            ((Success<? extends T2>) o2).value(),
            ((Success<? extends T3>) o3).value(),
            ((Success<? extends T4>) o4).value(),
            ((Success<? extends T5>) o5).value(),
            ((Success<? extends T6>) o6).value(),
            ((Success<? extends T7>) o7).value(),
            ((Success<? extends T8>) o8).value()
        ));
    }

    /**
     * Sequences a collection of {@code Outcome}s into {@code Outcome<Seq<T>>}, fail-fast.
     *
     * <pre>{@code
     * Outcome<Seq<String>> ok = Outcome.sequence(List.of(
     *     Outcome.success("a"), Outcome.success("b")));
     * // Success(List("a", "b"))
     *
     * Outcome<Seq<String>> fail = Outcome.sequence(List.of(
     *     Outcome.success("a"), Outcome.failure(Cause.of("bad"))));
     * // Failure("bad") — fail-fast
     * }</pre>
     *
     * @param outcomes the outcomes to sequence, must not be null or contain null
     * @param <T>      the type of the success values
     * @return {@code Success(Seq<T>)} if all succeed, or the first {@code Failure}
     */
    static <T> Outcome<Seq<T>> sequence(Iterable<? extends Outcome<? extends T>> outcomes) {
        Objects.requireNonNull(outcomes, "outcomes must not be null");
        ArrayList<T> values = new ArrayList<>();
        for (Outcome<? extends T> element : outcomes) {
            Outcome<T> o = narrow(Objects.requireNonNull(element, "outcomes must not contain null"));
            if (o.isFailure()) return failure(((Failure<T>) o).cause());
            values.add(((Success<T>) o).value());
        }
        return success(List.ofAll(values));
    }

    /**
     * Applies {@code mapper} to each element and sequences the results, fail-fast.
     *
     * <p>If the mapper throws a non-fatal exception or returns null, that element is a
     * {@link Failure} with the exception (a {@link NullPointerException} for null), as in
     * {@link #flatMap(CheckedFunction)}. The elements after the first failure are not mapped.
     *
     * <pre>{@code
     * Outcome<Seq<Integer>> ok = Outcome.traverse(
     *     List.of("1", "2", "3"),
     *     s -> Outcome.of(() -> Integer.parseInt(s)));
     * // Success(List(1, 2, 3))
     *
     * Outcome<Seq<Integer>> fail = Outcome.traverse(
     *     List.of("1", "bad"),
     *     s -> Outcome.of(() -> Integer.parseInt(s)));
     * // Failure(Cause.of(NumberFormatException)) — fail-fast
     * }</pre>
     *
     * @param elements the elements to traverse, must not be null
     * @param mapper   the function mapping each element to an {@code Outcome}, must not be null
     * @param <A>      the type of the input elements
     * @param <T>      the type of the success values
     * @return {@code Success(Seq<T>)} if all succeed, or the first {@code Failure}
     */
    @SuppressWarnings("java:S1181")
    static <A, T> Outcome<Seq<T>> traverse(
            Iterable<A> elements,
            CheckedFunction<? super A, ? extends Outcome<? extends T>> mapper) {
        Objects.requireNonNull(elements, "elements must not be null");
        Objects.requireNonNull(mapper, "mapper must not be null");
        ArrayList<T> values = new ArrayList<>();
        for (A a : elements) {
            Outcome<T> o;
            try {
                o = narrow(Objects.requireNonNull(mapper.apply(a), "mapper returned null Outcome"));
            } catch (Throwable t) {
                if (isFatal(t)) sneakyThrow(t);
                return failure(Cause.of(t));
            }
            if (o.isFailure()) return failure(((Failure<T>) o).cause());
            values.add(((Success<T>) o).value());
        }
        return success(List.ofAll(values));
    }

    // ---- Accumulating combinators ----

    /**
     * Combines two {@code Outcome}s into a {@code Tuple2}, accumulating ALL errors.
     *
     * <p>Unlike {@link #zip(Outcome, Outcome) zip}, which short-circuits on the first Failure,
     * this method inspects every input and collects all failures into a {@link CompositeCause}.
     *
     * <pre>{@code
     * Outcome<Tuple2<String, Integer>> both = Outcome.zipAccumulating(
     *     Outcome.success("hello"), Outcome.success(42));
     * // Success(Tuple2("hello", 42))
     *
     * Outcome<Tuple2<String, Integer>> fail = Outcome.zipAccumulating(
     *     Outcome.failure(Cause.of("bad1")), Outcome.failure(Cause.of("bad2")));
     * // Failure(CompositeCause["bad1", "bad2"]) — both errors collected
     * }</pre>
     *
     * @param o1   the first outcome, must not be null
     * @param o2   the second outcome, must not be null
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @return {@code Success(Tuple2(v1, v2))} if both succeed, or {@code Failure(CompositeCause)} with all errors
     */
    static <T1, T2> Outcome<Tuple2<T1, T2>> zipAccumulating(
            Outcome<? extends T1> o1, Outcome<? extends T2> o2) {
        Objects.requireNonNull(o1, "o1 must not be null");
        Objects.requireNonNull(o2, "o2 must not be null");
        ArrayList<Cause> errors = new ArrayList<>();
        if (o1.isFailure()) errors.add(((Failure<?>) o1).cause());
        if (o2.isFailure()) errors.add(((Failure<?>) o2).cause());
        if (!errors.isEmpty()) return failure(Cause.all(errors));
        return success(Tuple.of(((Success<? extends T1>) o1).value(), ((Success<? extends T2>) o2).value()));
    }

    /**
     * Combines three {@code Outcome}s into a {@code Tuple3}, accumulating ALL errors.
     *
     * @param o1   the first outcome, must not be null
     * @param o2   the second outcome, must not be null
     * @param o3   the third outcome, must not be null
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @return {@code Success(Tuple3(v1, v2, v3))} if all succeed, or {@code Failure(CompositeCause)} with all errors
     */
    static <T1, T2, T3> Outcome<Tuple3<T1, T2, T3>> zipAccumulating(
            Outcome<? extends T1> o1, Outcome<? extends T2> o2, Outcome<? extends T3> o3) {
        Objects.requireNonNull(o1, "o1 must not be null");
        Objects.requireNonNull(o2, "o2 must not be null");
        Objects.requireNonNull(o3, "o3 must not be null");
        ArrayList<Cause> errors = new ArrayList<>();
        if (o1.isFailure()) errors.add(((Failure<?>) o1).cause());
        if (o2.isFailure()) errors.add(((Failure<?>) o2).cause());
        if (o3.isFailure()) errors.add(((Failure<?>) o3).cause());
        if (!errors.isEmpty()) return failure(Cause.all(errors));
        return success(Tuple.of(
            ((Success<? extends T1>) o1).value(),
            ((Success<? extends T2>) o2).value(),
            ((Success<? extends T3>) o3).value()
        ));
    }

    /**
     * Combines four {@code Outcome}s into a {@code Tuple4}, accumulating ALL errors.
     *
     * @param o1   the first outcome, must not be null
     * @param o2   the second outcome, must not be null
     * @param o3   the third outcome, must not be null
     * @param o4   the fourth outcome, must not be null
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @param <T4> the type of the fourth value
     * @return {@code Success(Tuple4(v1..v4))} if all succeed, or {@code Failure(CompositeCause)} with all errors
     *
     * <pre>{@code
     * Outcome<Tuple4<String, String, String, String>> quad = Outcome.zipAccumulating(
     *     Outcome.success("a"), Outcome.success("b"),
     *     Outcome.success("c"), Outcome.success("d"));
     * // quad is Success(Tuple4("a", "b", "c", "d"))
     * }</pre>
     */
    static <T1, T2, T3, T4> Outcome<Tuple4<T1, T2, T3, T4>> zipAccumulating(
            Outcome<? extends T1> o1, Outcome<? extends T2> o2, Outcome<? extends T3> o3, Outcome<? extends T4> o4) {
        Objects.requireNonNull(o1, "o1 must not be null");
        Objects.requireNonNull(o2, "o2 must not be null");
        Objects.requireNonNull(o3, "o3 must not be null");
        Objects.requireNonNull(o4, "o4 must not be null");
        ArrayList<Cause> errors = new ArrayList<>();
        if (o1.isFailure()) errors.add(((Failure<?>) o1).cause());
        if (o2.isFailure()) errors.add(((Failure<?>) o2).cause());
        if (o3.isFailure()) errors.add(((Failure<?>) o3).cause());
        if (o4.isFailure()) errors.add(((Failure<?>) o4).cause());
        if (!errors.isEmpty()) return failure(Cause.all(errors));
        return success(Tuple.of(
            ((Success<? extends T1>) o1).value(),
            ((Success<? extends T2>) o2).value(),
            ((Success<? extends T3>) o3).value(),
            ((Success<? extends T4>) o4).value()
        ));
    }

    /**
     * Combines five {@code Outcome}s into a {@code Tuple5}, accumulating ALL errors.
     *
     * @param o1   the first outcome, must not be null
     * @param o2   the second outcome, must not be null
     * @param o3   the third outcome, must not be null
     * @param o4   the fourth outcome, must not be null
     * @param o5   the fifth outcome, must not be null
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @param <T4> the type of the fourth value
     * @param <T5> the type of the fifth value
     * @return {@code Success(Tuple5(v1..v5))} if all succeed, or {@code Failure(CompositeCause)} with all errors
     *
     * <pre>{@code
     * Outcome<Tuple5<String, String, String, String, String>> five =
     *     Outcome.zipAccumulating(
     *         Outcome.success("a"), Outcome.success("b"), Outcome.success("c"),
     *         Outcome.success("d"), Outcome.success("e"));
     * // five is Success(Tuple5("a", "b", "c", "d", "e"))
     * }</pre>
     */
    static <T1, T2, T3, T4, T5> Outcome<Tuple5<T1, T2, T3, T4, T5>> zipAccumulating(
            Outcome<? extends T1> o1, Outcome<? extends T2> o2, Outcome<? extends T3> o3,
            Outcome<? extends T4> o4, Outcome<? extends T5> o5) {
        Objects.requireNonNull(o1, "o1 must not be null");
        Objects.requireNonNull(o2, "o2 must not be null");
        Objects.requireNonNull(o3, "o3 must not be null");
        Objects.requireNonNull(o4, "o4 must not be null");
        Objects.requireNonNull(o5, "o5 must not be null");
        ArrayList<Cause> errors = new ArrayList<>();
        if (o1.isFailure()) errors.add(((Failure<?>) o1).cause());
        if (o2.isFailure()) errors.add(((Failure<?>) o2).cause());
        if (o3.isFailure()) errors.add(((Failure<?>) o3).cause());
        if (o4.isFailure()) errors.add(((Failure<?>) o4).cause());
        if (o5.isFailure()) errors.add(((Failure<?>) o5).cause());
        if (!errors.isEmpty()) return failure(Cause.all(errors));
        return success(Tuple.of(
            ((Success<? extends T1>) o1).value(),
            ((Success<? extends T2>) o2).value(),
            ((Success<? extends T3>) o3).value(),
            ((Success<? extends T4>) o4).value(),
            ((Success<? extends T5>) o5).value()
        ));
    }

    /**
     * Combines six {@code Outcome}s into a {@code Tuple6}, accumulating ALL errors.
     *
     * @param o1   the first outcome, must not be null
     * @param o2   the second outcome, must not be null
     * @param o3   the third outcome, must not be null
     * @param o4   the fourth outcome, must not be null
     * @param o5   the fifth outcome, must not be null
     * @param o6   the sixth outcome, must not be null
     * @param <T1> the type of the first value
     * @param <T2> the type of the second value
     * @param <T3> the type of the third value
     * @param <T4> the type of the fourth value
     * @param <T5> the type of the fifth value
     * @param <T6> the type of the sixth value
     * @return {@code Success(Tuple6(v1..v6))} if all succeed, or {@code Failure(CompositeCause)} with all errors
     *
     * <pre>{@code
     * Outcome<Tuple6<String, String, String, String, String, String>> six =
     *     Outcome.zipAccumulating(
     *         Outcome.success("a"), Outcome.success("b"), Outcome.success("c"),
     *         Outcome.success("d"), Outcome.success("e"), Outcome.success("f"));
     * // six is Success(Tuple6("a", "b", "c", "d", "e", "f"))
     * }</pre>
     */
    static <T1, T2, T3, T4, T5, T6> Outcome<Tuple6<T1, T2, T3, T4, T5, T6>> zipAccumulating(
            Outcome<? extends T1> o1, Outcome<? extends T2> o2, Outcome<? extends T3> o3,
            Outcome<? extends T4> o4, Outcome<? extends T5> o5, Outcome<? extends T6> o6) {
        Objects.requireNonNull(o1, "o1 must not be null");
        Objects.requireNonNull(o2, "o2 must not be null");
        Objects.requireNonNull(o3, "o3 must not be null");
        Objects.requireNonNull(o4, "o4 must not be null");
        Objects.requireNonNull(o5, "o5 must not be null");
        Objects.requireNonNull(o6, "o6 must not be null");
        ArrayList<Cause> errors = new ArrayList<>();
        if (o1.isFailure()) errors.add(((Failure<?>) o1).cause());
        if (o2.isFailure()) errors.add(((Failure<?>) o2).cause());
        if (o3.isFailure()) errors.add(((Failure<?>) o3).cause());
        if (o4.isFailure()) errors.add(((Failure<?>) o4).cause());
        if (o5.isFailure()) errors.add(((Failure<?>) o5).cause());
        if (o6.isFailure()) errors.add(((Failure<?>) o6).cause());
        if (!errors.isEmpty()) return failure(Cause.all(errors));
        return success(Tuple.of(
            ((Success<? extends T1>) o1).value(),
            ((Success<? extends T2>) o2).value(),
            ((Success<? extends T3>) o3).value(),
            ((Success<? extends T4>) o4).value(),
            ((Success<? extends T5>) o5).value(),
            ((Success<? extends T6>) o6).value()
        ));
    }

    /**
     * Combines seven {@code Outcome}s into a {@code Tuple7}, accumulating ALL errors.
     *
     * @param o1   the first outcome, must not be null
     * @param o2   the second outcome, must not be null
     * @param o3   the third outcome, must not be null
     * @param o4   the fourth outcome, must not be null
     * @param o5   the fifth outcome, must not be null
     * @param o6   the sixth outcome, must not be null
     * @param o7   the seventh outcome, must not be null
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
     * Outcome<Tuple7<String, String, String, String, String, String, String>> seven =
     *     Outcome.zipAccumulating(
     *         Outcome.success("a"), Outcome.success("b"), Outcome.success("c"),
     *         Outcome.success("d"), Outcome.success("e"), Outcome.success("f"),
     *         Outcome.success("g"));
     * // seven is Success(Tuple7("a", "b", "c", "d", "e", "f", "g"))
     * }</pre>
     */
    static <T1, T2, T3, T4, T5, T6, T7> Outcome<Tuple7<T1, T2, T3, T4, T5, T6, T7>> zipAccumulating(
            Outcome<? extends T1> o1, Outcome<? extends T2> o2, Outcome<? extends T3> o3, Outcome<? extends T4> o4,
            Outcome<? extends T5> o5, Outcome<? extends T6> o6, Outcome<? extends T7> o7) {
        Objects.requireNonNull(o1, "o1 must not be null");
        Objects.requireNonNull(o2, "o2 must not be null");
        Objects.requireNonNull(o3, "o3 must not be null");
        Objects.requireNonNull(o4, "o4 must not be null");
        Objects.requireNonNull(o5, "o5 must not be null");
        Objects.requireNonNull(o6, "o6 must not be null");
        Objects.requireNonNull(o7, "o7 must not be null");
        ArrayList<Cause> errors = new ArrayList<>();
        if (o1.isFailure()) errors.add(((Failure<?>) o1).cause());
        if (o2.isFailure()) errors.add(((Failure<?>) o2).cause());
        if (o3.isFailure()) errors.add(((Failure<?>) o3).cause());
        if (o4.isFailure()) errors.add(((Failure<?>) o4).cause());
        if (o5.isFailure()) errors.add(((Failure<?>) o5).cause());
        if (o6.isFailure()) errors.add(((Failure<?>) o6).cause());
        if (o7.isFailure()) errors.add(((Failure<?>) o7).cause());
        if (!errors.isEmpty()) return failure(Cause.all(errors));
        return success(Tuple.of(
            ((Success<? extends T1>) o1).value(),
            ((Success<? extends T2>) o2).value(),
            ((Success<? extends T3>) o3).value(),
            ((Success<? extends T4>) o4).value(),
            ((Success<? extends T5>) o5).value(),
            ((Success<? extends T6>) o6).value(),
            ((Success<? extends T7>) o7).value()
        ));
    }

    /**
     * Combines eight {@code Outcome}s into a {@code Tuple8}, accumulating ALL errors.
     *
     * @param o1   the first outcome, must not be null
     * @param o2   the second outcome, must not be null
     * @param o3   the third outcome, must not be null
     * @param o4   the fourth outcome, must not be null
     * @param o5   the fifth outcome, must not be null
     * @param o6   the sixth outcome, must not be null
     * @param o7   the seventh outcome, must not be null
     * @param o8   the eighth outcome, must not be null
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
     * Outcome<Tuple8<String, String, String, String, String, String, String, String>> eight =
     *     Outcome.zipAccumulating(
     *         Outcome.success("a"), Outcome.success("b"), Outcome.success("c"),
     *         Outcome.success("d"), Outcome.success("e"), Outcome.success("f"),
     *         Outcome.success("g"), Outcome.success("h"));
     * // eight is Success(Tuple8("a", "b", "c", "d", "e", "f", "g", "h"))
     * }</pre>
     */
    static <T1, T2, T3, T4, T5, T6, T7, T8> Outcome<Tuple8<T1, T2, T3, T4, T5, T6, T7, T8>> zipAccumulating(
            Outcome<? extends T1> o1, Outcome<? extends T2> o2, Outcome<? extends T3> o3, Outcome<? extends T4> o4,
            Outcome<? extends T5> o5, Outcome<? extends T6> o6, Outcome<? extends T7> o7, Outcome<? extends T8> o8) {
        Objects.requireNonNull(o1, "o1 must not be null");
        Objects.requireNonNull(o2, "o2 must not be null");
        Objects.requireNonNull(o3, "o3 must not be null");
        Objects.requireNonNull(o4, "o4 must not be null");
        Objects.requireNonNull(o5, "o5 must not be null");
        Objects.requireNonNull(o6, "o6 must not be null");
        Objects.requireNonNull(o7, "o7 must not be null");
        Objects.requireNonNull(o8, "o8 must not be null");
        ArrayList<Cause> errors = new ArrayList<>();
        if (o1.isFailure()) errors.add(((Failure<?>) o1).cause());
        if (o2.isFailure()) errors.add(((Failure<?>) o2).cause());
        if (o3.isFailure()) errors.add(((Failure<?>) o3).cause());
        if (o4.isFailure()) errors.add(((Failure<?>) o4).cause());
        if (o5.isFailure()) errors.add(((Failure<?>) o5).cause());
        if (o6.isFailure()) errors.add(((Failure<?>) o6).cause());
        if (o7.isFailure()) errors.add(((Failure<?>) o7).cause());
        if (o8.isFailure()) errors.add(((Failure<?>) o8).cause());
        if (!errors.isEmpty()) return failure(Cause.all(errors));
        return success(Tuple.of(
            ((Success<? extends T1>) o1).value(),
            ((Success<? extends T2>) o2).value(),
            ((Success<? extends T3>) o3).value(),
            ((Success<? extends T4>) o4).value(),
            ((Success<? extends T5>) o5).value(),
            ((Success<? extends T6>) o6).value(),
            ((Success<? extends T7>) o7).value(),
            ((Success<? extends T8>) o8).value()
        ));
    }

    /**
     * Sequences a collection of {@code Outcome}s into {@code Outcome<Seq<T>>}, accumulating all errors.
     *
     * <p>Unlike {@link #sequence(Iterable) sequence}, which short-circuits on the first Failure,
     * this method inspects every input and collects all failures into a {@link CompositeCause}.
     *
     * <pre>{@code
     * Outcome<Seq<String>> ok = Outcome.sequenceAccumulating(List.of(
     *     Outcome.success("a"), Outcome.success("b")));
     * // Success(List("a", "b"))
     *
     * Outcome<Seq<String>> fail = Outcome.sequenceAccumulating(List.of(
     *     Outcome.failure(Cause.of("e1")), Outcome.failure(Cause.of("e2"))));
     * // Failure(CompositeCause["e1", "e2"]) — all errors collected
     * }</pre>
     *
     * @param outcomes the outcomes to sequence, must not be null or contain null
     * @param <T>      the type of the success values
     * @return {@code Success(Seq<T>)} if all succeed, or {@code Failure(CompositeCause)} with all errors
     */
    static <T> Outcome<Seq<T>> sequenceAccumulating(Iterable<? extends Outcome<? extends T>> outcomes) {
        Objects.requireNonNull(outcomes, "outcomes must not be null");
        ArrayList<T> values = new ArrayList<>();
        ArrayList<Cause> errors = new ArrayList<>();
        for (Outcome<? extends T> element : outcomes) {
            Outcome<T> o = narrow(Objects.requireNonNull(element, "outcomes must not contain null"));
            if (o.isFailure()) errors.add(((Failure<T>) o).cause());
            else values.add(((Success<T>) o).value());
        }
        if (!errors.isEmpty()) return failure(Cause.all(errors));
        return success(List.ofAll(values));
    }

    /**
     * Applies {@code mapper} to each element and accumulates all errors.
     *
     * <p>Unlike {@link #traverse(Iterable, CheckedFunction) traverse}, which short-circuits on the
     * first Failure, this method applies the mapper to every element and collects all failures
     * into a {@link CompositeCause}, in the order of the elements. An exception thrown by the mapper
     * is one of them, a null result too (a {@link NullPointerException}). Fatal throwables
     * ({@link InterruptedException}, {@link VirtualMachineError}, etc.) are rethrown immediately.
     *
     * @param elements the elements to traverse (must not be null)
     * @param mapper the function mapping each element to an {@code Outcome} (must not be null)
     * @param <A> the type of the input elements
     * @param <T> the type of the success values
     * @return {@code Success(Seq<T>)} if all succeed, or {@code Failure(CompositeCause)} with all errors
     *
     * <pre>{@code
     * // All succeed
     * Outcome<Seq<Integer>> ok = Outcome.traverseAccumulating(
     *     List.of("1", "2", "3"),
     *     s -> Outcome.of(() -> Integer.parseInt(s)));
     * // ok is Success(List(1, 2, 3))
     *
     * // Multiple failures — all errors accumulated
     * Outcome<Seq<Integer>> fail = Outcome.traverseAccumulating(
     *     List.of("1", "bad1", "bad2"),
     *     s -> Outcome.of(() -> Integer.parseInt(s)));
     * // Failure(CompositeCause[NumberFormatException("bad1"), NumberFormatException("bad2")])
     * }</pre>
     */
    @SuppressWarnings("java:S1181")
    static <A, T> Outcome<Seq<T>> traverseAccumulating(
            Iterable<A> elements,
            CheckedFunction<? super A, ? extends Outcome<? extends T>> mapper) {
        Objects.requireNonNull(elements, "elements must not be null");
        Objects.requireNonNull(mapper, "mapper must not be null");
        ArrayList<T> values = new ArrayList<>();
        ArrayList<Cause> errors = new ArrayList<>();
        for (A a : elements) {
            Outcome<T> o;
            try {
                o = narrow(Objects.requireNonNull(mapper.apply(a), "mapper returned null Outcome"));
            } catch (Throwable t) {
                if (isFatal(t)) sneakyThrow(t);
                errors.add(Cause.of(t));
                continue;
            }
            if (o.isFailure()) errors.add(((Failure<T>) o).cause());
            else values.add(((Success<T>) o).value());
        }
        if (!errors.isEmpty()) return failure(Cause.all(errors));
        return success(List.ofAll(values));
    }

    // ---- Value<T> contract ----

    /**
     * Returns {@code true} — {@code Outcome} always contains at most one value.
     *
     * @return {@code true}
     */
    @Override
    default boolean isSingleValued() {
        return true;
    }

    /**
     * Returns {@code false} — {@code Outcome} is a synchronous type.
     *
     * @return {@code false}
     */
    @Override
    default boolean isAsync() {
        return false;
    }

    /**
     * Returns {@code false} — {@code Outcome} eagerly evaluates its value.
     *
     * @return {@code false}
     */
    @Override
    default boolean isLazy() {
        return false;
    }

    /**
     * Returns the string prefix {@code "Outcome"} used by Vavr's {@code toString()} convention.
     *
     * @return {@code "Outcome"}
     */
    @Override
    default String stringPrefix() {
        return "Outcome";
    }

    /**
     * Transforms the success value using a standard {@link Function}.
     *
     * <p>This is the {@link Value} abstract method overload using {@code java.util.function.Function}.
     * It coexists with {@link #map(CheckedFunction)} which accepts checked functions.
     *
     * <p>If this is a {@link Success}, applies {@code mapper} to the value and wraps the result
     * in a new {@link Success}. If this is a {@link Failure}, the mapper is not invoked.
     * If the mapper throws a non-fatal exception, it is captured as a {@link Failure}.
     *
     * <pre>{@code
     * Outcome<String> ok = Outcome.success("hello");
     * Outcome<Integer> mapped = ok.map(String::length);
     * assert mapped.get() == 5;
     * }</pre>
     *
     * @param mapper the function to apply to the success value, must not be null
     * @param <U>    the type of the mapped value
     * @return a new {@link Success} with the mapped value, or the original {@link Failure}
     * @throws NullPointerException if {@code mapper} is null
     */
    @Override
    <U> Outcome<U> map(Function<? super T, ? extends U> mapper);

    /**
     * Executes the given action with the success value using a standard {@link Consumer}.
     *
     * <p>This is the {@link Value} abstract method overload using {@code java.util.function.Consumer}.
     * It coexists with {@link #peek(CheckedConsumer)} which accepts checked consumers.
     *
     * <p>If this is a {@link Success}, executes the action and returns this instance.
     * If this is a {@link Failure}, the action is not invoked.
     * If the action throws a non-fatal exception, it is captured as a {@link Failure}.
     *
     * <pre>{@code
     * Outcome<String> ok = Outcome.success("hello");
     * ok.peek(v -> System.out.println("Got: " + v));
     * }</pre>
     *
     * @param action the action to execute with the success value, must not be null
     * @return this outcome unchanged, or a new {@link Failure} if the action throws
     * @throws NullPointerException if {@code action} is null
     */
    @Override
    Outcome<T> peek(Consumer<? super T> action);

    // ---- Functional interfaces ----

    /**
     * A supplier that may throw checked exceptions.
     *
     * <p>Used by {@link Outcome#of(CheckedSupplier)} and {@link Outcome#orElse(CheckedSupplier)}
     * to safely capture computations that may throw. It is a {@link Supplier}, so it can be passed
     * to any API that takes one.
     *
     * <pre>{@code
     * Outcome.CheckedSupplier<String> read = () -> Files.readString(Path.of("data.txt"));
     * Outcome<String> content = Outcome.of(read);
     * }</pre>
     *
     * @param <T> the type of the result
     */
    @FunctionalInterface
    interface CheckedSupplier<T> extends Supplier<T> {

        /**
         * Gets a result, possibly throwing a checked exception.
         *
         * @return the result
         * @throws Throwable if unable to compute the result
         */
        T getChecked() throws Throwable;

        /**
         * Delegates to {@link #getChecked()}. An exception is rethrown unwrapped, even a checked
         * one that this method does not declare.
         *
         * @return the result
         */
        @Override
        default T get() {
            try {
                return getChecked();
            } catch (Throwable t) {
                throw Outcome.<RuntimeException>sneakyThrow(t);
            }
        }
    }

    /**
     * A function that may throw checked exceptions.
     *
     * <p>Used by {@link Outcome#map(CheckedFunction)}, {@link Outcome#flatMap(CheckedFunction)},
     * {@link Outcome#mapCause(CheckedFunction)}, and {@link Outcome#flatMapCause(CheckedFunction)}
     * to safely capture transformations that may throw. It is a {@link Function}, so it can be
     * passed to any API that takes one, and a lambda given to {@code map} always selects the
     * checked overload.
     *
     * <pre>{@code
     * Outcome.CheckedFunction<Path, String> read = Files::readString;
     * Outcome<String> content = Outcome.success(Path.of("data.txt")).map(read);
     * }</pre>
     *
     * @param <T> the type of the input
     * @param <R> the type of the result
     */
    @FunctionalInterface
    interface CheckedFunction<T, R> extends Function<T, R> {

        /**
         * Applies this function to the given argument, possibly throwing a checked exception.
         *
         * @param value the input value
         * @return the result
         * @throws Throwable if unable to compute the result
         */
        R applyChecked(T value) throws Throwable;

        /**
         * Delegates to {@link #applyChecked(Object)}. An exception is rethrown unwrapped, even a
         * checked one that this method does not declare.
         *
         * @param value the input value
         * @return the result
         */
        @Override
        default R apply(T value) {
            try {
                return applyChecked(value);
            } catch (Throwable t) {
                throw Outcome.<RuntimeException>sneakyThrow(t);
            }
        }
    }

    /**
     * A consumer that may throw checked exceptions.
     *
     * <p>Used by {@link Outcome#peek(CheckedConsumer)}, {@link Outcome#peekCause(CheckedConsumer)},
     * and {@link Outcome#tap(CheckedConsumer, CheckedConsumer)} to safely execute side-effect
     * actions that may throw. It is a {@link Consumer}, so it can be passed to any API that takes
     * one, and a lambda given to {@code peek} always selects the checked overload.
     *
     * <pre>{@code
     * Outcome.CheckedConsumer<String> write = s -> Files.writeString(Path.of("out.txt"), s);
     * Outcome<String> written = Outcome.success("hello").peek(write);
     * }</pre>
     *
     * @param <T> the type of the input
     */
    @FunctionalInterface
    interface CheckedConsumer<T> extends Consumer<T> {

        /**
         * Performs an action on the given value, possibly throwing a checked exception.
         *
         * @param value the input value
         * @throws Throwable if unable to perform the action
         */
        void acceptChecked(T value) throws Throwable;

        /**
         * Delegates to {@link #acceptChecked(Object)}. An exception is rethrown unwrapped, even a
         * checked one that this method does not declare.
         *
         * @param value the input value
         */
        @Override
        default void accept(T value) {
            try {
                acceptChecked(value);
            } catch (Throwable t) {
                throw Outcome.<RuntimeException>sneakyThrow(t);
            }
        }
    }

    /**
     * A predicate that may throw checked exceptions.
     *
     * <p>Used by {@link Outcome#filter(CheckedPredicate, Supplier)} to safely test
     * conditions that may throw. It is a {@link Predicate}, so it can be passed to any API that
     * takes one.
     *
     * <pre>{@code
     * Outcome.CheckedPredicate<Path> notEmpty = p -> Files.size(p) > 0;
     * Outcome<Path> file = Outcome.success(Path.of("data.txt"))
     *     .filter(notEmpty, () -> Cause.of("file is empty"));
     * }</pre>
     *
     * @param <T> the type of the input
     */
    @FunctionalInterface
    interface CheckedPredicate<T> extends Predicate<T> {

        /**
         * Tests the given value, possibly throwing a checked exception.
         *
         * @param value the input value
         * @return {@code true} if the value matches, {@code false} otherwise
         * @throws Throwable if unable to evaluate the predicate
         */
        boolean testChecked(T value) throws Throwable;

        /**
         * Delegates to {@link #testChecked(Object)}. An exception is rethrown unwrapped, even a
         * checked one that this method does not declare.
         *
         * @param value the input value
         * @return {@code true} if the value matches, {@code false} otherwise
         */
        @Override
        default boolean test(T value) {
            try {
                return testChecked(value);
            } catch (Throwable t) {
                throw Outcome.<RuntimeException>sneakyThrow(t);
            }
        }
    }

    // ---- Internal helpers ----

    /**
     * Returns {@code true} if the throwable is fatal and must not be captured.
     * Fatal throwables are rethrown by {@link #of(CheckedSupplier)} instead of
     * being wrapped in a {@link Failure}.
     *
     * <p>Follows Vavr's classification of fatal throwables.
     */
    private static boolean isFatal(Throwable t) {
        return t instanceof InterruptedException
                || t instanceof LinkageError
                || t instanceof ThreadDeath
                || t instanceof VirtualMachineError;
    }

    /**
     * Rethrows any throwable without declaring it, bypassing checked exception rules.
     * Never returns; the declared return type lets a caller write {@code throw sneakyThrow(t)}.
     */
    @SuppressWarnings("unchecked")
    private static <E extends Throwable> E sneakyThrow(Throwable t) throws E {
        throw (E) t;
    }

    // ---- Records ----

    /**
     * A successful outcome containing a value.
     *
     * <p>As a Java record, {@code Success} automatically provides value-based
     * {@code equals()}, {@code hashCode()}, and {@code toString()} implementations.
     * The {@code value} component may be null.
     *
     * @param value the success value, may be null
     * @param <T>   the type of the value
     */
    record Success<T>(T value) implements Outcome<T> {
        private static final long serialVersionUID = 1L;

        @Override
        public boolean isSuccess() {
            return true;
        }

        @Override
        public boolean isFailure() {
            return false;
        }

        @Override
        public boolean isEmpty() {
            return false;
        }

        @Override
        public T get() {
            return value;
        }

        @Override
        public io.vavr.collection.Iterator<T> iterator() {
            return io.vavr.collection.Iterator.of(value);
        }

        @Override
        public Either<Cause, T> toEither() {
            return Either.right(value);
        }

        @Override
        public Try<T> toTry() {
            return Try.success(value);
        }

        @Override
        public Validation<Cause, T> toValidation() {
            return Validation.valid(value);
        }

        @Override
        public AsyncOutcome<T> toAsync() {
            return AsyncOutcome.success(value);
        }

        @Override
        public AsyncOutcome<T> toAsync(Executor executor) {
            Objects.requireNonNull(executor, "executor must not be null");
            return AsyncOutcome.supplyOutcome(() -> this, executor);
        }

        @SuppressWarnings("java:S1181")
        @Override
        public <U> Outcome<U> map(CheckedFunction<? super T, ? extends U> mapper) {
            Objects.requireNonNull(mapper, "mapper must not be null");
            try {
                return Outcome.success(mapper.apply(value));
            } catch (Throwable t) {
                if (isFatal(t)) {
                    sneakyThrow(t);
                }
                return Outcome.failure(Cause.of(t));
            }
        }

        @SuppressWarnings("java:S1181")
        @Override
        public <U> Outcome<U> map(Function<? super T, ? extends U> mapper) {
            Objects.requireNonNull(mapper, "mapper must not be null");
            try {
                return Outcome.success(mapper.apply(value));
            } catch (Throwable t) {
                if (isFatal(t)) {
                    sneakyThrow(t);
                }
                return Outcome.failure(Cause.of(t));
            }
        }

        @SuppressWarnings("java:S1181")
        @Override
        public <U> Outcome<U> flatMap(CheckedFunction<? super T, ? extends Outcome<? extends U>> mapper) {
            Objects.requireNonNull(mapper, "mapper must not be null");
            try {
                return Outcome.narrow(Objects.requireNonNull(mapper.apply(value), "mapper returned null Outcome"));
            } catch (Throwable t) {
                if (isFatal(t)) {
                    sneakyThrow(t);
                }
                return Outcome.failure(Cause.of(t));
            }
        }

        @Override
        public Outcome<T> mapCause(CheckedFunction<? super Cause, ? extends Cause> mapper) {
            Objects.requireNonNull(mapper, "mapper must not be null");
            return this;
        }

        @Override
        public Outcome<T> flatMapCause(CheckedFunction<? super Cause, ? extends Outcome<? extends T>> mapper) {
            Objects.requireNonNull(mapper, "mapper must not be null");
            return this;
        }

        @SuppressWarnings("java:S1181")
        @Override
        public Outcome<T> filter(CheckedPredicate<? super T> predicate, Supplier<? extends Cause> causeSupplier) {
            Objects.requireNonNull(predicate, "predicate must not be null");
            Objects.requireNonNull(causeSupplier, "causeSupplier must not be null");
            try {
                if (predicate.test(value)) {
                    return this;
                }
                return Outcome.failure(
                        Objects.requireNonNull(causeSupplier.get(), "causeSupplier returned null Cause"));
            } catch (Throwable t) {
                if (isFatal(t)) {
                    sneakyThrow(t);
                }
                return Outcome.failure(Cause.of(t));
            }
        }

        @SuppressWarnings("java:S1181")
        @Override
        public Outcome<T> peek(CheckedConsumer<? super T> action) {
            Objects.requireNonNull(action, "action must not be null");
            try {
                action.accept(value);
                return this;
            } catch (Throwable t) {
                if (isFatal(t)) {
                    sneakyThrow(t);
                }
                return Outcome.failure(Cause.of(t));
            }
        }

        @SuppressWarnings("java:S1181")
        @Override
        public Outcome<T> peek(Consumer<? super T> action) {
            Objects.requireNonNull(action, "action must not be null");
            try {
                action.accept(value);
                return this;
            } catch (Throwable t) {
                if (isFatal(t)) {
                    sneakyThrow(t);
                }
                return Outcome.failure(Cause.of(t));
            }
        }

        @Override
        public Outcome<T> peekCause(CheckedConsumer<? super Cause> action) {
            Objects.requireNonNull(action, "action must not be null");
            return this;
        }

        @SuppressWarnings("java:S1181")
        @Override
        public Outcome<T> tap(CheckedConsumer<? super T> successAction, CheckedConsumer<? super Cause> failureAction) {
            Objects.requireNonNull(successAction, "successAction must not be null");
            Objects.requireNonNull(failureAction, "failureAction must not be null");
            try {
                successAction.accept(value);
                return this;
            } catch (Throwable t) {
                if (isFatal(t)) {
                    sneakyThrow(t);
                }
                return Outcome.failure(Cause.of(t));
            }
        }

        @Override
        public Outcome<T> recover(CheckedFunction<? super Cause, ? extends T> mapper) {
            Objects.requireNonNull(mapper, "mapper must not be null");
            return this;
        }

        @Override
        public Outcome<T> recoverWith(CheckedFunction<? super Cause, ? extends Outcome<? extends T>> mapper) {
            Objects.requireNonNull(mapper, "mapper must not be null");
            return this;
        }

        @Override
        public Outcome<T> orElse(CheckedSupplier<? extends Outcome<? extends T>> supplier) {
            Objects.requireNonNull(supplier, "supplier must not be null");
            return this;
        }

        @Override
        public Outcome<T> orElse(Outcome<? extends T> other) {
            Objects.requireNonNull(other, "other must not be null");
            return this;
        }

        @Override
        public <R> R fold(Function<? super Cause, ? extends R> onFailure,
                          Function<? super T, ? extends R> onSuccess) {
            Objects.requireNonNull(onFailure, "onFailure must not be null");
            Objects.requireNonNull(onSuccess, "onSuccess must not be null");
            return onSuccess.apply(value);
        }
    }

    /**
     * A failed outcome containing a {@link Cause}.
     *
     * <p>As a Java record, {@code Failure} automatically provides value-based
     * {@code equals()}, {@code hashCode()}, and {@code toString()} implementations.
     * Note that cause equality depends on the underlying {@link Cause} implementation.
     *
     * @param cause the failure cause, must not be null
     * @param <T>   the type of the (absent) success value
     */
    record Failure<T>(Cause cause) implements Outcome<T> {
        private static final long serialVersionUID = 1L;

        /**
         * Validates that the cause is not null.
         */
        public Failure {
            Objects.requireNonNull(cause, "cause must not be null");
        }

        @Override
        public boolean isSuccess() {
            return false;
        }

        @Override
        public boolean isFailure() {
            return true;
        }

        @Override
        public boolean isEmpty() {
            return true;
        }

        @Override
        public T get() {
            throw new NoSuchElementException("get() on Failure(" + cause.message() + ")");
        }

        @Override
        public io.vavr.collection.Iterator<T> iterator() {
            return io.vavr.collection.Iterator.empty();
        }

        @Override
        public Either<Cause, T> toEither() {
            return Either.left(cause);
        }

        @Override
        public Try<T> toTry() {
            return Try.failure(cause.toException());
        }

        @Override
        public Validation<Cause, T> toValidation() {
            return Validation.invalid(cause);
        }

        @Override
        public AsyncOutcome<T> toAsync() {
            return AsyncOutcome.failure(cause);
        }

        @Override
        public AsyncOutcome<T> toAsync(Executor executor) {
            Objects.requireNonNull(executor, "executor must not be null");
            return AsyncOutcome.supplyOutcome(() -> this, executor);
        }

        @SuppressWarnings("unchecked")
        @Override
        public <U> Outcome<U> map(CheckedFunction<? super T, ? extends U> mapper) {
            Objects.requireNonNull(mapper, "mapper must not be null");
            return (Outcome<U>) this;
        }

        @SuppressWarnings("unchecked")
        @Override
        public <U> Outcome<U> map(Function<? super T, ? extends U> mapper) {
            Objects.requireNonNull(mapper, "mapper must not be null");
            return (Outcome<U>) this;
        }

        @SuppressWarnings("unchecked")
        @Override
        public <U> Outcome<U> flatMap(CheckedFunction<? super T, ? extends Outcome<? extends U>> mapper) {
            Objects.requireNonNull(mapper, "mapper must not be null");
            return (Outcome<U>) this;
        }

        @SuppressWarnings("java:S1181")
        @Override
        public Outcome<T> mapCause(CheckedFunction<? super Cause, ? extends Cause> mapper) {
            Objects.requireNonNull(mapper, "mapper must not be null");
            try {
                return Outcome.failure(Objects.requireNonNull(mapper.apply(cause), "mapper returned null Cause"));
            } catch (Throwable t) {
                if (isFatal(t)) {
                    sneakyThrow(t);
                }
                return Outcome.failure(Cause.of(t));
            }
        }

        @SuppressWarnings("java:S1181")
        @Override
        public Outcome<T> flatMapCause(CheckedFunction<? super Cause, ? extends Outcome<? extends T>> mapper) {
            Objects.requireNonNull(mapper, "mapper must not be null");
            try {
                return Outcome.narrow(Objects.requireNonNull(mapper.apply(cause), "mapper returned null Outcome"));
            } catch (Throwable t) {
                if (isFatal(t)) {
                    sneakyThrow(t);
                }
                return Outcome.failure(Cause.of(t));
            }
        }

        @Override
        public Outcome<T> filter(CheckedPredicate<? super T> predicate, Supplier<? extends Cause> causeSupplier) {
            Objects.requireNonNull(predicate, "predicate must not be null");
            Objects.requireNonNull(causeSupplier, "causeSupplier must not be null");
            return this;
        }

        @Override
        public Outcome<T> peek(CheckedConsumer<? super T> action) {
            Objects.requireNonNull(action, "action must not be null");
            return this;
        }

        @Override
        public Outcome<T> peek(Consumer<? super T> action) {
            Objects.requireNonNull(action, "action must not be null");
            return this;
        }

        @SuppressWarnings("java:S1181")
        @Override
        public Outcome<T> peekCause(CheckedConsumer<? super Cause> action) {
            Objects.requireNonNull(action, "action must not be null");
            try {
                action.accept(cause);
                return this;
            } catch (Throwable t) {
                if (isFatal(t)) {
                    sneakyThrow(t);
                }
                return Outcome.failure(Cause.all(cause, Cause.of(t)));
            }
        }

        @SuppressWarnings("java:S1181")
        @Override
        public Outcome<T> tap(CheckedConsumer<? super T> successAction, CheckedConsumer<? super Cause> failureAction) {
            Objects.requireNonNull(successAction, "successAction must not be null");
            Objects.requireNonNull(failureAction, "failureAction must not be null");
            try {
                failureAction.accept(cause);
                return this;
            } catch (Throwable t) {
                if (isFatal(t)) {
                    sneakyThrow(t);
                }
                return Outcome.failure(Cause.all(cause, Cause.of(t)));
            }
        }

        @SuppressWarnings("java:S1181")
        @Override
        public Outcome<T> recover(CheckedFunction<? super Cause, ? extends T> mapper) {
            Objects.requireNonNull(mapper, "mapper must not be null");
            try {
                return Outcome.success(mapper.apply(cause));
            } catch (Throwable t) {
                if (isFatal(t)) {
                    sneakyThrow(t);
                }
                return Outcome.failure(Cause.of(t));
            }
        }

        @SuppressWarnings("java:S1181")
        @Override
        public Outcome<T> recoverWith(CheckedFunction<? super Cause, ? extends Outcome<? extends T>> mapper) {
            Objects.requireNonNull(mapper, "mapper must not be null");
            try {
                return Outcome.narrow(Objects.requireNonNull(mapper.apply(cause), "mapper returned null Outcome"));
            } catch (Throwable t) {
                if (isFatal(t)) {
                    sneakyThrow(t);
                }
                return Outcome.failure(Cause.of(t));
            }
        }

        @SuppressWarnings("java:S1181")
        @Override
        public Outcome<T> orElse(CheckedSupplier<? extends Outcome<? extends T>> supplier) {
            Objects.requireNonNull(supplier, "supplier must not be null");
            try {
                return Outcome.narrow(Objects.requireNonNull(supplier.get(), "supplier returned null Outcome"));
            } catch (Throwable t) {
                if (isFatal(t)) {
                    sneakyThrow(t);
                }
                return Outcome.failure(Cause.of(t));
            }
        }

        @Override
        public Outcome<T> orElse(Outcome<? extends T> other) {
            Objects.requireNonNull(other, "other must not be null");
            return Outcome.narrow(other);
        }

        @Override
        public <R> R fold(Function<? super Cause, ? extends R> onFailure,
                          Function<? super T, ? extends R> onSuccess) {
            Objects.requireNonNull(onFailure, "onFailure must not be null");
            Objects.requireNonNull(onSuccess, "onSuccess must not be null");
            return onFailure.apply(cause);
        }
    }
}
