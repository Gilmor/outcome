package cz.gil.outcome;

import java.io.Serial;
import java.util.Objects;

/**
 * A {@link RuntimeException} that bridges Outcome's {@link Cause} error model
 * to Java's exception-based APIs.
 *
 * <p>{@code CauseException} is the mechanism used when converting {@code Outcome}
 * failures to exceptional completions (e.g., {@code CompletionStage} interop).
 * It wraps a {@link Cause} so that the original typed error can be recovered
 * via pattern matching:
 *
 * <pre>{@code
 * try {
 *     throw new CauseException(Cause.of("not found"));
 * } catch (CauseException e) {
 *     Cause cause = e.cause();
 *     System.out.println(cause.message()); // "not found"
 * }
 *
 * // Recovery in a stage: the exception arrives inside a CompletionException
 * stage.exceptionally(ex -> {
 *     if (ex.getCause() instanceof CauseException ce && ce.cause() instanceof MyError err) {
 *         return handleMyError(err);
 *     }
 *     return fallback;
 * });
 * }</pre>
 *
 * <p>When the wrapped {@link Cause} has an {@link Cause#exception() exception} (an
 * {@link Cause.ExceptionalCause} or a custom cause that overrides the method), the
 * original {@link Throwable} is preserved in the standard Java exception chain
 * and accessible via {@link #getCause()}.
 *
 * <p>This class can also be obtained conveniently via {@link Cause#toException()}.
 *
 * @see Cause#toException()
 */
public class CauseException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final Cause cause;

    /**
     * Creates a new {@code CauseException} wrapping the given {@link Cause}.
     *
     * <p>The throwable of {@link Cause#exception()}, if there is one, is passed to the
     * {@link RuntimeException} constructor so that {@link #getCause()} returns the
     * original exception.
     *
     * <p>A custom cause is carried even if its methods throw: the message is then the
     * name of its class, and {@link #getCause()} is null.
     *
     * <pre>{@code
     * Cause simple = Cause.of("error");
     * CauseException ex1 = new CauseException(simple);
     * // ex1.getCause() == null
     *
     * Cause exceptional = Cause.of(new IOException("disk full"));
     * CauseException ex2 = new CauseException(exceptional);
     * // ex2.getCause() instanceof IOException
     * }</pre>
     *
     * @param cause the Cause to bridge, must not be null
     * @throws NullPointerException if {@code cause} is null
     */
    public CauseException(Cause cause) {
        super(
                messageOf(Objects.requireNonNull(cause, "cause must not be null")),
                extractThrowable(cause)
        );
        this.cause = cause;
    }

    /**
     * Returns the original typed {@link Cause} for type-safe recovery and pattern matching.
     *
     * <p>This is distinct from {@link #getCause()}, which returns the underlying
     * {@link Throwable} (if any) from the Java exception chain.
     *
     * <pre>{@code
     * CauseException ex = new CauseException(Cause.of("not found"));
     * Cause cause = ex.cause();  // the typed Cause
     * Throwable t = ex.getCause(); // null (no underlying throwable)
     * }</pre>
     *
     * @return the wrapped Cause, never null
     */
    public Cause cause() {
        return cause;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (obj == null || getClass() != obj.getClass()) return false;
        CauseException other = (CauseException) obj;
        return cause.equals(other.cause);
    }

    @Override
    public int hashCode() {
        return cause.hashCode();
    }

    /**
     * Returns a string representation including the class name and the wrapped cause's message.
     *
     * @return string representation
     */
    @Override
    public String toString() {
        return "CauseException(" + messageOf(cause) + ")";
    }

    /** A cause written by a user may break its contract; it must be carried anyway. */
    private static String messageOf(Cause cause) {
        try {
            return cause.message();
        } catch (Throwable broken) {
            return cause.getClass().getName();
        }
    }

    private static Throwable extractThrowable(Cause cause) {
        try {
            return cause.exception().orElse(null);
        } catch (Throwable broken) { // a null Optional included
            return null;
        }
    }
}
