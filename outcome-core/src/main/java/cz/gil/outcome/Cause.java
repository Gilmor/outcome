package cz.gil.outcome;

import java.io.Serializable;
import java.util.Objects;
import java.util.Optional;

import io.vavr.collection.Seq;
import io.vavr.collection.Vector;

/**
 * Base interface for error types in the Outcome library.
 *
 * <p>{@code Cause} is intentionally non-sealed so that users can define their own
 * sealed error hierarchies:
 *
 * <pre>{@code
 * sealed interface PaymentError extends Cause {
 *     record InsufficientFunds(String message) implements PaymentError {}
 *     record CardDeclined(String message, String reason) implements PaymentError {
 *         @Override public String message() { return message + ": " + reason; }
 *     }
 * }
 *
 * Cause simple = Cause.of("something went wrong");
 * Cause wrapped = Cause.of(new IOException("disk full"));
 * Cause contextual = Cause.of("file write failed", new IOException("disk full"));
 * }</pre>
 *
 * <p>Built-in implementations {@link SimpleCause} and {@link ExceptionalCause} cover
 * common cases. For domain-specific errors, extend {@code Cause} with a sealed interface
 * and the compiler will enforce exhaustive pattern matching.
 *
 * @see SimpleCause
 * @see ExceptionalCause
 */
public interface Cause extends Serializable {

    /**
     * Returns a human-readable error message describing this cause.
     *
     * @return non-null error message
     */
    String message();

    /**
     * Returns the throwable behind this cause, if there is exactly one.
     *
     * <p>Empty by default. {@link ExceptionalCause} returns its throwable; {@link CompositeCause}
     * is empty, because it may hold several (ask its {@link CompositeCause#causes() causes}).
     * A custom cause that carries an exception may override this method; {@link #toException()} then
     * keeps it as the {@link Throwable#getCause() cause} of the exception.
     *
     * <pre>{@code
     * IOException io = new IOException("disk full");
     * assert Cause.of(io).exception().get() == io;
     * assert Cause.of("not found").exception().isEmpty();
     * }</pre>
     *
     * @return the underlying throwable, or an empty {@code Optional}
     */
    default Optional<Throwable> exception() {
        return Optional.empty();
    }

    /**
     * Converts this {@code Cause} into a {@link CauseException} for use in
     * exception-based APIs (e.g., {@code CompletionStage} interop).
     *
     * <pre>{@code
     * // Simple cause:
     * Cause cause = Cause.of("not found");
     * CauseException ex = cause.toException();
     * // ex.getMessage() == "not found"
     * // ex.cause() == cause
     *
     * // ExceptionalCause preserves the original throwable chain:
     * Cause exceptional = Cause.of("I/O error", new IOException("disk full"));
     * CauseException ex2 = exceptional.toException();
     * // ex2.getCause() instanceof IOException
     *
     * // Useful for CompletionStage interop:
     * CompletableFuture.failedFuture(cause.toException());
     * }</pre>
     *
     * @return a {@link CauseException} wrapping this cause
     * @see CauseException
     */
    default CauseException toException() {
        return new CauseException(this);
    }

    /**
     * Returns the original {@link #exception() exception} behind this cause, or a
     * {@link CauseException} carrying this cause if there is none.
     *
     * <p>Meant for the boundary with exception-based code that tells failures apart by the type of
     * the exception. A message given to {@link #of(String, Throwable)} is not part of the original
     * exception; use {@link #toException()} to keep the whole cause.
     *
     * <p>A custom cause whose {@code exception()} throws or returns null counts as one without an
     * exception.
     *
     * <pre>{@code
     * IOException io = new IOException("disk full");
     * assert Cause.of(io).toThrowable() == io;
     * assert Cause.of("not found").toThrowable() instanceof CauseException;
     * }</pre>
     *
     * @return the original throwable, or a {@link CauseException} wrapping this cause
     */
    default Throwable toThrowable() {
        Throwable original;
        try {
            original = exception().orElse(null);
        } catch (Throwable broken) { // a null Optional included
            original = null;
        }
        return original != null ? original : toException();
    }

    /**
     * Creates a simple text-based cause.
     *
     * <pre>{@code
     * Cause cause = Cause.of("something went wrong");
     * assert cause.message().equals("something went wrong");
     * }</pre>
     *
     * @param message the error message, must not be null
     * @return a {@link SimpleCause} with the given message
     * @throws NullPointerException if {@code message} is null
     */
    static Cause of(String message) {
        Objects.requireNonNull(message, "message must not be null");
        return new SimpleCause(message);
    }

    /**
     * Creates a cause that wraps an exception, using the throwable's message
     * (or class name as fallback) as the cause message.
     *
     * <p>A {@link CauseException} only carries a {@code Cause} through an exception-based API, so
     * the original {@code Cause} it carries is returned, the same instance. An
     * {@link Outcome} converted to a {@code Try} or a {@code CompletionStage} and back keeps its cause.
     * Other wrapping exceptions are not unwrapped.
     *
     * <pre>{@code
     * Cause cause = Cause.of(new IOException("disk full"));
     * assert cause.message().equals("disk full");
     *
     * // When throwable has no message, class name is used
     * Cause npe = Cause.of(new NullPointerException());
     * assert npe.message().equals("java.lang.NullPointerException");
     *
     * // A CauseException gives back the cause it carries
     * Cause original = Cause.of("not found");
     * assert Cause.of(original.toException()) == original;
     * }</pre>
     *
     * @param throwable the underlying throwable, must not be null
     * @return an {@link ExceptionalCause} wrapping the throwable, or the {@code Cause} carried by a
     *         {@link CauseException}
     * @throws NullPointerException if {@code throwable} is null
     */
    static Cause of(Throwable throwable) {
        Objects.requireNonNull(throwable, "throwable must not be null");
        if (throwable instanceof CauseException carrier) {
            return carrier.cause();
        }
        String msg = throwable.getMessage();
        String message = msg != null ? msg : throwable.getClass().getName();
        return new ExceptionalCause(message, throwable);
    }

    /**
     * Creates a cause that wraps an exception with a custom message.
     *
     * <pre>{@code
     * Cause cause = Cause.of("file write failed", new IOException("disk full"));
     * assert cause.message().equals("file write failed");
     * }</pre>
     *
     * @param message   the error message, must not be null
     * @param throwable the underlying throwable, must not be null
     * @return an {@link ExceptionalCause} with the given message and throwable
     * @throws NullPointerException if {@code message} or {@code throwable} is null
     */
    static Cause of(String message, Throwable throwable) {
        Objects.requireNonNull(message, "message must not be null");
        Objects.requireNonNull(throwable, "throwable must not be null");
        return new ExceptionalCause(message, throwable);
    }

    /**
     * Creates a composite cause aggregating multiple causes.
     *
     * <p>Nested {@link CompositeCause} instances are automatically flattened into a single level.
     * If only one cause remains after flattening, it is returned directly without wrapping.
     *
     * <pre>{@code
     * Cause composite = Cause.all(Cause.of("a"), Cause.of("b"), Cause.of("c"));
     * // composite is a CompositeCause with 3 causes
     *
     * Cause single = Cause.all(Cause.of("only one"));
     * // single is the SimpleCause itself, not a CompositeCause
     *
     * Cause flat = Cause.all(Cause.of("a"), Cause.all(Cause.of("b"), Cause.of("c")));
     * // flat is a CompositeCause with 3 causes: [a, b, c]
     * }</pre>
     *
     * @param first the first cause, must not be null
     * @param rest  additional causes
     * @return a single {@link Cause} or a {@link CompositeCause} aggregating all causes
     * @throws NullPointerException if {@code first} is null
     */
    static Cause all(Cause first, Cause... rest) {
        Objects.requireNonNull(first, "first cause must not be null");
        Vector<Cause> all = Vector.of(first);
        for (Cause c : rest) {
            Objects.requireNonNull(c, "cause must not be null");
            all = all.append(c);
        }
        return flattenAndWrap(all);
    }

    /**
     * Creates a composite cause from an iterable of causes.
     *
     * <p>Nested {@link CompositeCause} instances are automatically flattened into a single level.
     * If only one cause remains after flattening, it is returned directly without wrapping.
     *
     * <pre>{@code
     * List<Cause> errors = collectValidationErrors();
     * Cause composite = Cause.all(errors);
     * }</pre>
     *
     * @param causes the causes to aggregate, must not be null or empty
     * @return a single {@link Cause} or a {@link CompositeCause} aggregating all causes
     * @throws IllegalArgumentException if {@code causes} is empty
     * @throws NullPointerException     if {@code causes} is null
     */
    static Cause all(Iterable<? extends Cause> causes) {
        Objects.requireNonNull(causes, "causes must not be null");
        Vector<Cause> seq = Vector.ofAll(causes);
        if (seq.isEmpty()) {
            throw new IllegalArgumentException("causes must not be empty");
        }
        seq.forEach(c -> Objects.requireNonNull(c, "cause must not be null"));
        return flattenAndWrap(seq);
    }

    private static Cause flattenAndWrap(Seq<Cause> causes) {
        Seq<Cause> flattened = causes.flatMap(c ->
                c instanceof CompositeCause composite ? composite.causes() : Vector.of(c)
        );
        return flattened.size() == 1 ? flattened.head() : new CompositeCause(flattened);
    }

    /**
     * A simple text-based cause carrying only an error message.
     *
     * <p>As a Java record, {@code SimpleCause} automatically provides value-based
     * {@code equals()}, {@code hashCode()}, and {@code toString()} implementations.
     *
     * @param message the error message, must not be null
     */
    record SimpleCause(String message) implements Cause {
        private static final long serialVersionUID = 1L;

        public SimpleCause {
            Objects.requireNonNull(message, "message must not be null");
        }
    }

    /**
     * A cause that wraps an underlying {@link Throwable} together with an error message.
     *
     * <p>As a Java record, {@code ExceptionalCause} automatically provides
     * {@code equals()}, {@code hashCode()}, and {@code toString()} based on all
     * component fields. Note that {@code Throwable} uses identity equality, so two
     * {@code ExceptionalCause} instances are equal only if they wrap the exact same
     * throwable instance.
     *
     * @param message   the error message, must not be null
     * @param throwable the underlying throwable, must not be null
     */
    record ExceptionalCause(String message, Throwable throwable) implements Cause {
        private static final long serialVersionUID = 1L;

        public ExceptionalCause {
            Objects.requireNonNull(message, "message must not be null");
            Objects.requireNonNull(throwable, "throwable must not be null");
        }

        /**
         * Returns the wrapped throwable, never empty.
         *
         * @return the underlying throwable
         */
        @Override
        public Optional<Throwable> exception() {
            return Optional.of(throwable);
        }
    }
}
