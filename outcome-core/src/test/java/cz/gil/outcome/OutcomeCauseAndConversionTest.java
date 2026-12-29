package cz.gil.outcome;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

import io.vavr.control.Either;
import io.vavr.control.Option;
import io.vavr.control.Try;
import io.vavr.control.Validation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Causes, conversions, fold and side effects on the synchronous types. */
@Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class OutcomeCauseAndConversionTest {

    private static final Cause ERR = Cause.of("err");
    private static final Outcome<String> OK = Outcome.success("ok");
    private static final Outcome<String> FAIL = Outcome.failure(ERR);

    /** A domain cause that carries nothing but text. */
    record Domain(String message) implements Cause {}

    // --- the checked interfaces are the JDK ones ---

    @Test
    void shouldRethrowCheckedExceptionUnwrappedFromInheritedJdkMethod() {
        IOException io = new IOException("io");
        Outcome.CheckedFunction<String, String> function = s -> { throw io; };
        Outcome.CheckedConsumer<String> consumer = s -> { throw io; };
        Outcome.CheckedSupplier<String> supplier = () -> { throw io; };
        Outcome.CheckedPredicate<String> predicate = s -> { throw io; };
        Function<String, String> jdkFunction = function;
        Consumer<String> jdkConsumer = consumer;
        Supplier<String> jdkSupplier = supplier;
        Predicate<String> jdkPredicate = predicate;

        assertThatThrownBy(() -> jdkFunction.apply("x")).isSameAs(io);
        assertThatThrownBy(() -> jdkConsumer.accept("x")).isSameAs(io);
        assertThatThrownBy(jdkSupplier::get).isSameAs(io);
        assertThatThrownBy(() -> jdkPredicate.test("x")).isSameAs(io);
    }

    @Test
    void shouldDelegateInheritedJdkMethodToCheckedOne() {
        Outcome.CheckedFunction<String, Integer> function = String::length;
        Outcome.CheckedSupplier<String> supplier = () -> "s";
        Outcome.CheckedPredicate<String> predicate = String::isEmpty;
        AtomicReference<String> seen = new AtomicReference<>();
        Outcome.CheckedConsumer<String> consumer = seen::set;

        consumer.accept("seen");

        assertThat(function.andThen(n -> n + 1).apply("abc")).isEqualTo(4);
        assertThat(supplier.get()).isEqualTo("s");
        assertThat(predicate.negate().test("")).isFalse();
        assertThat(seen).hasValue("seen");
    }

    // --- S2 ---

    @Test
    void shouldExposeCauseAsOption() {
        Option<Cause> some = FAIL.causeOption();

        assertThat(some.get()).isSameAs(ERR);
        assertThat(OK.causeOption().isEmpty()).isTrue();
        assertThat(Outcome.success(null).causeOption().isEmpty()).isTrue();
    }

    // --- fold (results and exceptions of each branch: OutcomeTest, section fold) ---

    @Test
    void shouldPropagateCheckedExceptionFromFoldUnchanged() {
        IOException io = new IOException("io");
        Outcome.CheckedFunction<Object, String> thrower = x -> { throw io; };

        assertThatThrownBy(() -> OK.fold(c -> "f", thrower)).isSameAs(io);
        assertThatThrownBy(() -> FAIL.fold(thrower, v -> v)).isSameAs(io);
    }

    // --- S4 ---

    @Test
    void shouldFlattenCompositeOriginalBeforeThrownCause() {
        Cause a = Cause.of("a");
        Cause b = Cause.of("b");
        RuntimeException ex = new RuntimeException("x");
        Outcome<String> failed = Outcome.failure(Cause.all(a, b));

        assertThat(failed.peekCause(c -> { throw ex; })).isEqualTo(Outcome.failure(Cause.all(a, b, Cause.of(ex))));
        assertThat(failed.tap(v -> { }, c -> { throw ex; }))
                .isEqualTo(Outcome.failure(Cause.all(a, b, Cause.of(ex))));
    }

    @Test
    void shouldKeepOnlyThrownCauseWhenActionOnSuccessThrows() {
        RuntimeException ex = new RuntimeException("x");

        assertThat(OK.peek(v -> { throw ex; })).isEqualTo(Outcome.failure(Cause.of(ex)));
        assertThat(OK.tap(v -> { throw ex; }, c -> { })).isEqualTo(Outcome.failure(Cause.of(ex)));
    }

    @Test
    void shouldReplaceCauseWhenTranslatingFunctionThrows() {
        RuntimeException ex = new RuntimeException("x");
        Outcome<String> replaced = Outcome.failure(Cause.of(ex));

        assertThat(FAIL.recover(c -> { throw ex; })).isEqualTo(replaced);
        assertThat(FAIL.recoverWith(c -> { throw ex; })).isEqualTo(replaced);
        assertThat(FAIL.orElse(() -> { throw ex; })).isEqualTo(replaced);
        assertThat(FAIL.mapCause(c -> { throw ex; })).isEqualTo(replaced);
        assertThat(FAIL.flatMapCause(c -> { throw ex; })).isEqualTo(replaced);
    }

    @Test
    void shouldNameWhatWasNullWhenFunctionReturnsNull() {
        assertNullNamed(OK.flatMap(v -> null), "mapper returned null Outcome");
        assertNullNamed(FAIL.flatMapCause(c -> null), "mapper returned null Outcome");
        assertNullNamed(FAIL.recoverWith(c -> null), "mapper returned null Outcome");
        assertNullNamed(FAIL.mapCause(c -> null), "mapper returned null Cause");
        assertNullNamed(FAIL.orElse(() -> null), "supplier returned null Outcome");
        assertNullNamed(OK.filter(v -> false, () -> null), "causeSupplier returned null Cause");
    }

    private static void assertNullNamed(Outcome<?> outcome, String message) {
        assertThat(outcome.causeOption().get().exception().get())
                .isInstanceOf(NullPointerException.class)
                .hasMessage(message);
    }

    // --- S5 ---

    @Test
    void shouldConvertToValidationKeepingCause() {
        Validation<Cause, String> valid = OK.toValidation();
        Validation<Cause, String> invalid = FAIL.toValidation();

        assertThat(valid.get()).isEqualTo("ok");
        assertThat(invalid.getError()).isSameAs(ERR);
        assertThat(Outcome.success(null).toValidation().isValid()).isTrue();
    }

    @Test
    void shouldFollowVavrContractInConversionsWithReplacement() {
        RuntimeException ex = new RuntimeException("replacement");
        Either<String, String> either = FAIL.toEither("left");
        Try<String> tried = FAIL.toTry(() -> ex);
        Validation<String, String> validation = FAIL.toValidation("invalid");

        assertThat(either.getLeft()).isEqualTo("left");
        assertThat(tried.getCause()).isSameAs(ex);
        assertThat(validation.getError()).isEqualTo("invalid");
        assertThat(OK.toEither("left").get()).isEqualTo("ok");
    }

    // --- S6 ---

    @Test
    void shouldExposeExceptionOnlyOnExceptionalCause() {
        IOException io = new IOException("io");

        assertThat(Cause.of(io).exception()).containsSame(io);
        assertThat(Cause.of("text", io).exception()).containsSame(io);
        assertThat(Cause.of("text").exception()).isEmpty();
        assertThat(Cause.all(Cause.of(io), Cause.of(io)).exception()).isEmpty();
        assertThat(new Domain("d").exception()).isEmpty();
    }

    // --- S7 ---

    @Test
    void shouldReturnCarriedCauseFromCauseException() {
        Domain domain = new Domain("d");
        IOException io = new IOException("io");
        CauseException carrier = domain.toException();

        assertThat(Cause.of(carrier)).isSameAs(domain);
        assertThat(Cause.of("text", carrier).exception()).containsSame(carrier);
        Cause exceptional = Cause.of(io);
        assertThat(Cause.of(exceptional.toException())).isSameAs(exceptional);
    }

    @Test
    void shouldNotUnwrapCompletionExceptionInCauseOf() {
        CompletionException wrapper = new CompletionException(new Domain("d").toException());

        assertThat(Cause.of(wrapper).exception()).containsSame(wrapper);
    }

    @Test
    void shouldKeepSameCauseThroughTry() {
        Domain domain = new Domain("d");
        Outcome<String> original = Outcome.failure(domain);

        assertThat(Outcome.fromTry(original.toTry()).causeOption().get()).isSameAs(domain);
        assertThat(Outcome.of(() -> original.toTry().get()).causeOption().get()).isSameAs(domain);
    }

    @Test
    void shouldKeepSameCauseThroughCompletionStage() {
        Domain domain = new Domain("d");
        AsyncOutcome<String> original = Outcome.<String>failure(domain).toAsync();

        Outcome<String> back = AsyncOutcome.of(original.toCompletionStage().toCompletableFuture()).join();
        Outcome<String> longer = AsyncOutcome.of(original.toCompletionStage()
                .thenApply(s -> s + "!").thenApply(s -> s + "?").toCompletableFuture()).join();

        assertThat(back.causeOption().get()).isSameAs(domain);
        assertThat(longer.causeOption().get()).isSameAs(domain);
    }

    // --- S8 ---

    @Test
    void shouldReturnGivenAlternativeOnlyOnFailure() {
        Outcome<String> other = Outcome.success("other");

        assertThat(FAIL.orElse(other)).isSameAs(other);
        assertThat(OK.orElse(other)).isSameAs(OK);
        assertThat(FAIL.orElse(Outcome.failure(Cause.of("second"))).causeOption().get().message())
                .isEqualTo("second");
        Outcome<Integer> integer = Outcome.success(1);
        Outcome<Number> number = Outcome.<Number>failure(ERR).orElse(integer);
        assertThat(number.get()).isEqualTo(1);
    }

    @Test
    void shouldRejectNullAlternative() {
        assertThatThrownBy(() -> OK.orElse((Outcome<String>) null))
                .isInstanceOf(NullPointerException.class).hasMessage("other must not be null");
        assertThatThrownBy(() -> FAIL.orElse((Outcome<String>) null))
                .isInstanceOf(NullPointerException.class).hasMessage("other must not be null");
    }
}
