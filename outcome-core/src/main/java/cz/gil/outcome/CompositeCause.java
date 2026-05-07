package cz.gil.outcome;

import java.io.Serializable;
import java.util.Objects;

import io.vavr.collection.Seq;

/**
 * An aggregation of multiple {@link Cause} instances, supporting filtering and flattening.
 *
 * <p>{@code CompositeCause} is created exclusively through the {@link Cause#all(Cause, Cause...)}
 * or {@link Cause#all(Iterable)} factory methods. It automatically flattens nested composites
 * so that the internal structure is always a single-level sequence of non-composite causes.
 *
 * <p>The {@link #message()} result is computed lazily and cached — no string concatenation
 * occurs until {@code message()} is actually called.
 *
 * <pre>{@code
 * Cause composite = Cause.all(
 *     Cause.of("validation failed"),
 *     Cause.of("missing field"),
 *     Cause.of("invalid format")
 * );
 * // message() lazily joins: "validation failed; missing field; invalid format"
 * System.out.println(composite.message());
 *
 * // Filter by type
 * Seq<Cause.SimpleCause> simples = ((CompositeCause) composite).filter(Cause.SimpleCause.class);
 * }</pre>
 *
 * @see Cause#all(Cause, Cause...)
 * @see Cause#all(Iterable)
 */
public final class CompositeCause implements Cause {

    private static final long serialVersionUID = 1L;

    private final Seq<Cause> causes;
    private transient volatile String cachedMessage;

    /**
     * Package-private constructor — creation only through {@link Cause#all(Cause, Cause...)}
     * or {@link Cause#all(Iterable)}.
     *
     * @param causes the flattened sequence of causes, must not be null or empty
     */
    CompositeCause(Seq<Cause> causes) {
        this.causes = causes;
    }

    /**
     * Returns a lazily-constructed message joining all cause messages with {@code "; "}.
     *
     * <pre>{@code
     * Cause composite = Cause.all(Cause.of("a"), Cause.of("b"));
     * assert composite.message().equals("a; b");
     * }</pre>
     *
     * @return the joined error message
     */
    @Override
    public String message() {
        String msg = cachedMessage;
        if (msg == null) {
            msg = causes.map(Cause::message).mkString("; ");
            cachedMessage = msg;
        }
        return msg;
    }

    /**
     * Returns the sequence of causes aggregated in this composite.
     *
     * <pre>{@code
     * CompositeCause composite = (CompositeCause) Cause.all(Cause.of("a"), Cause.of("b"));
     * Seq<Cause> causes = composite.causes();
     * assert causes.size() == 2;
     * }</pre>
     *
     * @return the non-empty sequence of causes
     */
    public Seq<Cause> causes() {
        return causes;
    }

    /**
     * Filters the contained causes by type, returning only instances of the given class.
     *
     * <pre>{@code
     * Cause composite = Cause.all(
     *     Cause.of("text error"),
     *     Cause.of(new IOException("io error"))
     * );
     * Seq<Cause.ExceptionalCause> exceptions =
     *     ((CompositeCause) composite).filter(Cause.ExceptionalCause.class);
     * assert exceptions.size() == 1;
     * }</pre>
     *
     * @param type the class to filter by, must not be null
     * @param <T>  the cause subtype
     * @return a sequence of causes matching the given type
     */
    @SuppressWarnings("unchecked")
    public <T extends Cause> Seq<T> filter(Class<T> type) {
        return (Seq<T>) causes.filter(type::isInstance).map(type::cast);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof CompositeCause other)) return false;
        return causes.equals(other.causes);
    }

    @Override
    public int hashCode() {
        return causes.hashCode();
    }

    /**
     * Returns a string representation including the class name and contained causes.
     *
     * @return string representation
     */
    @Override
    public String toString() {
        return "CompositeCause(" + causes.mkString(", ") + ")";
    }
}
