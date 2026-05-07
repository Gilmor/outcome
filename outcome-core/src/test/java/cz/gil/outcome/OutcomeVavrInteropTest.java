package cz.gil.outcome;

import io.vavr.control.Either;
import io.vavr.control.Option;
import io.vavr.control.Try;
import org.junit.jupiter.api.Test;

import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OutcomeVavrInteropTest {

    // --- toEither ---

    @Test
    void shouldReturnRightWhenSuccessConvertedToEither() {
        Outcome<String> ok = Outcome.success("hello");
        Either<Cause, String> either = ok.toEither();
        assertThat(either.isRight()).isTrue();
        assertThat(either.get()).isEqualTo("hello");
    }

    @Test
    void shouldReturnLeftWhenFailureConvertedToEither() {
        Cause cause = Cause.of("error");
        Outcome<String> fail = Outcome.failure(cause);
        Either<Cause, String> either = fail.toEither();
        assertThat(either.isLeft()).isTrue();
        assertThat(either.getLeft()).isEqualTo(cause);
    }

    @Test
    void shouldRoundTripSuccessViaEither() {
        Outcome<String> original = Outcome.success("round-trip");
        Either<Cause, String> either = original.toEither();
        Outcome<String> recovered = Outcome.fromEither(either);
        assertThat(recovered.isSuccess()).isTrue();
        assertThat(recovered).isEqualTo(original);
    }

    @Test
    void shouldRoundTripFailureViaEither() {
        Cause cause = Cause.of("round-trip-failure");
        Outcome<String> original = Outcome.failure(cause);
        Either<Cause, String> either = original.toEither();
        Outcome<String> recovered = Outcome.fromEither(either);
        assertThat(recovered.isFailure()).isTrue();
        assertThat(recovered).isEqualTo(original);
    }

    // --- toTry / fromTry ---

    @Test
    void shouldReturnTrySuccessWhenSuccessConvertedToTry() {
        Outcome<String> ok = Outcome.success("hello");
        Try<String> tryValue = ok.toTry();
        assertThat(tryValue.isSuccess()).isTrue();
        assertThat(tryValue.get()).isEqualTo("hello");
    }

    @Test
    void shouldReturnTryFailureWithCauseExceptionWhenFailureConvertedToTry() {
        Cause cause = Cause.of("boom");
        Outcome<String> fail = Outcome.failure(cause);
        Try<String> tryValue = fail.toTry();
        assertThat(tryValue.isFailure()).isTrue();
        assertThat(tryValue.getCause()).isInstanceOf(CauseException.class);
        assertThat(((CauseException) tryValue.getCause()).cause()).isEqualTo(cause);
    }

    @Test
    void shouldRecoverOriginalCauseFromTryFailure() {
        Cause cause = Cause.of("original");
        Outcome<String> original = Outcome.failure(cause);
        Try<String> tryValue = original.toTry();
        Outcome<String> recovered = Outcome.fromTry(tryValue);
        assertThat(recovered.isFailure()).isTrue();
        assertThat(recovered).isEqualTo(original);
    }

    @Test
    void shouldReturnSuccessWhenFromTryReceivesTrySuccess() {
        Try<String> trySuccess = Try.success("value");
        Outcome<String> result = Outcome.fromTry(trySuccess);
        assertThat(result.isSuccess()).isTrue();
        assertThat(result).isEqualTo(Outcome.success("value"));
    }

    @Test
    void shouldRoundTripSuccessViaTry() {
        Outcome<String> original = Outcome.success("round-trip");
        Try<String> tryValue = original.toTry();
        Outcome<String> recovered = Outcome.fromTry(tryValue);
        assertThat(recovered.isSuccess()).isTrue();
        assertThat(recovered).isEqualTo(original);
    }

    @Test
    void shouldWrapPlainExceptionAsCauseWhenFromTryReceivesNonCauseException() {
        RuntimeException ex = new RuntimeException("plain error");
        Try<String> tryFailure = Try.failure(ex);
        Outcome<String> result = Outcome.fromTry(tryFailure);
        assertThat(result.isFailure()).isTrue();
        assertThat(result).isEqualTo(Outcome.failure(Cause.of(ex)));
    }

    // --- toOption / fromOption ---

    @Test
    void shouldReturnSomeWhenSuccessConvertedToOption() {
        Outcome<String> ok = Outcome.success("hello");
        Option<String> option = ok.toOption();
        assertThat(option.isDefined()).isTrue();
        assertThat(option.get()).isEqualTo("hello");
    }

    @Test
    void shouldReturnNoneWhenFailureConvertedToOption() {
        Outcome<String> fail = Outcome.failure(Cause.of("error"));
        Option<String> option = fail.toOption();
        assertThat(option.isEmpty()).isTrue();
    }

    @Test
    void shouldRoundTripSuccessViaOption() {
        Outcome<String> original = Outcome.success("round-trip");
        Option<String> option = original.toOption();
        Outcome<String> recovered = Outcome.fromOption(option, () -> Cause.of("absent"));
        assertThat(recovered.isSuccess()).isTrue();
        assertThat(recovered).isEqualTo(original);
    }

    // --- fromOption ---

    @Test
    void shouldReturnSuccessWhenFromOptionReceivesSome() {
        Outcome<String> result = Outcome.fromOption(Option.some("present"), () -> Cause.of("no value"));
        assertThat(result.isSuccess()).isTrue();
        assertThat(result).isEqualTo(Outcome.success("present"));
    }

    @Test
    void shouldReturnFailureWhenFromOptionReceivesNone() {
        Cause cause = Cause.of("no value");
        Outcome<String> result = Outcome.fromOption(Option.none(), () -> cause);
        assertThat(result.isFailure()).isTrue();
        assertThat(result).isEqualTo(Outcome.failure(cause));
    }

    // --- Value<T> contract ---

    @Test
    void shouldReturnValueWhenGetCalledOnSuccess() {
        Outcome<String> ok = Outcome.success("hello");
        assertThat(ok.get()).isEqualTo("hello");
    }

    @Test
    void shouldThrowWhenGetCalledOnFailure() {
        Outcome<String> fail = Outcome.failure(Cause.of("error"));
        assertThatThrownBy(fail::get)
                .isInstanceOf(NoSuchElementException.class);
    }

    @Test
    void shouldReturnFalseForIsEmptyOnSuccess() {
        Outcome<String> ok = Outcome.success("hello");
        assertThat(ok.isEmpty()).isFalse();
    }

    @Test
    void shouldReturnTrueForIsEmptyOnFailure() {
        Outcome<String> fail = Outcome.failure(Cause.of("error"));
        assertThat(fail.isEmpty()).isTrue();
    }

    @Test
    void shouldReturnSingleElementIteratorOnSuccess() {
        Outcome<String> ok = Outcome.success("hello");
        Iterator<String> it = ok.iterator();
        assertThat(it.hasNext()).isTrue();
        assertThat(it.next()).isEqualTo("hello");
        assertThat(it.hasNext()).isFalse();
    }

    @Test
    void shouldReturnEmptyIteratorOnFailure() {
        Outcome<String> fail = Outcome.failure(Cause.of("error"));
        Iterator<String> it = fail.iterator();
        assertThat(it.hasNext()).isFalse();
    }

    @Test
    void shouldReturnPresentOptionalOnSuccess() {
        Outcome<String> ok = Outcome.success("hello");
        Optional<String> opt = ok.toJavaOptional();
        assertThat(opt).isPresent();
        assertThat(opt.get()).isEqualTo("hello");
    }

    @Test
    void shouldReturnEmptyOptionalOnFailure() {
        Outcome<String> fail = Outcome.failure(Cause.of("error"));
        Optional<String> opt = fail.toJavaOptional();
        assertThat(opt).isEmpty();
    }

    @Test
    void shouldBeSingleValued() {
        assertThat(Outcome.success("any").isSingleValued()).isTrue();
        assertThat(Outcome.failure(Cause.of("any")).isSingleValued()).isTrue();
    }
}
