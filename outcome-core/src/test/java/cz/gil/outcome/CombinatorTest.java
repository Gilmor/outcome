package cz.gil.outcome;

import io.vavr.Tuple;
import io.vavr.Tuple2;
import io.vavr.Tuple3;
import io.vavr.Tuple4;
import io.vavr.Tuple5;
import io.vavr.Tuple6;
import io.vavr.Tuple7;
import io.vavr.Tuple8;
import io.vavr.collection.List;
import io.vavr.collection.Seq;
import org.junit.jupiter.api.Test;

import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CombinatorTest {

    private static final Executor DIRECT = Runnable::run;
    private static final Cause ERR1 = Cause.of("e1");
    private static final Cause ERR2 = Cause.of("e2");

    // =========================================================================
    // Outcome.zip
    // =========================================================================

    @Test
    void shouldZipTwoSuccessesIntoTuple() {
        Outcome<Tuple2<String, Integer>> result =
            Outcome.zip(Outcome.success("hello"), Outcome.success(42));
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEqualTo(Tuple.of("hello", 42));
    }

    @Test
    void shouldReturnFirstFailureWhenZip2FirstFails() {
        Outcome<Tuple2<String, Integer>> result =
            Outcome.zip(Outcome.failure(ERR1), Outcome.success(42));
        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<Tuple2<String, Integer>>) result).cause()).isEqualTo(ERR1);
    }

    @Test
    void shouldReturnFirstFailureWhenZip2SecondFails() {
        Outcome<Tuple2<String, Integer>> result =
            Outcome.zip(Outcome.success("hello"), Outcome.failure(ERR2));
        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<Tuple2<String, Integer>>) result).cause()).isEqualTo(ERR2);
    }

    @Test
    void shouldReturnFirstFailureWhenZip2BothFail() {
        Outcome<Tuple2<String, Integer>> result =
            Outcome.zip(Outcome.failure(ERR1), Outcome.failure(ERR2));
        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<Tuple2<String, Integer>>) result).cause()).isEqualTo(ERR1);
    }

    @Test
    void shouldPreserveNullSuccessValueInZip() {
        Outcome<Tuple2<String, String>> result =
            Outcome.zip(Outcome.success(null), Outcome.success("b"));
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEqualTo(Tuple.of(null, "b"));
    }

    @Test
    void shouldZipThreeSuccessesIntoTuple3() {
        Outcome<Tuple3<String, Integer, Boolean>> result =
            Outcome.zip(Outcome.success("a"), Outcome.success(1), Outcome.success(true));
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEqualTo(Tuple.of("a", 1, true));
    }

    @Test
    void shouldReturnFirstFailureFromZip3() {
        Outcome<Tuple3<String, Integer, Boolean>> result =
            Outcome.zip(Outcome.failure(ERR1), Outcome.success(1), Outcome.success(true));
        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<?>) result).cause()).isEqualTo(ERR1);
    }

    @Test
    void shouldZipFourSuccessesIntoTuple4() {
        Outcome<Tuple4<Integer, Integer, Integer, Integer>> result =
            Outcome.zip(Outcome.success(1), Outcome.success(2),
                        Outcome.success(3), Outcome.success(4));
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEqualTo(Tuple.of(1, 2, 3, 4));
    }

    @Test
    void shouldReturnFirstFailureFromZip4() {
        Outcome<Tuple4<Integer, Integer, Integer, Integer>> result =
            Outcome.zip(Outcome.success(1), Outcome.failure(ERR1),
                        Outcome.success(3), Outcome.success(4));
        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<?>) result).cause()).isEqualTo(ERR1);
    }

    @Test
    void shouldZipFiveSuccessesIntoTuple5() {
        Outcome<Tuple5<Integer, Integer, Integer, Integer, Integer>> result =
            Outcome.zip(Outcome.success(1), Outcome.success(2), Outcome.success(3),
                        Outcome.success(4), Outcome.success(5));
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEqualTo(Tuple.of(1, 2, 3, 4, 5));
    }

    @Test
    void shouldReturnFirstFailureFromZip5() {
        Outcome<Tuple5<Integer, Integer, Integer, Integer, Integer>> result =
            Outcome.zip(Outcome.success(1), Outcome.success(2), Outcome.failure(ERR2),
                        Outcome.success(4), Outcome.success(5));
        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<?>) result).cause()).isEqualTo(ERR2);
    }

    @Test
    void shouldZipSixSuccessesIntoTuple6() {
        Outcome<Tuple6<Integer, Integer, Integer, Integer, Integer, Integer>> result =
            Outcome.zip(Outcome.success(1), Outcome.success(2), Outcome.success(3),
                        Outcome.success(4), Outcome.success(5), Outcome.success(6));
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEqualTo(Tuple.of(1, 2, 3, 4, 5, 6));
    }

    @Test
    void shouldReturnFirstFailureFromZip6() {
        Outcome<Tuple6<Integer, Integer, Integer, Integer, Integer, Integer>> result =
            Outcome.zip(Outcome.success(1), Outcome.success(2), Outcome.success(3),
                        Outcome.failure(ERR1), Outcome.success(5), Outcome.success(6));
        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<?>) result).cause()).isEqualTo(ERR1);
    }

    @Test
    void shouldZipSevenSuccessesIntoTuple7() {
        Outcome<Tuple7<Integer, Integer, Integer, Integer, Integer, Integer, Integer>> result =
            Outcome.zip(Outcome.success(1), Outcome.success(2), Outcome.success(3),
                        Outcome.success(4), Outcome.success(5), Outcome.success(6),
                        Outcome.success(7));
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEqualTo(Tuple.of(1, 2, 3, 4, 5, 6, 7));
    }

    @Test
    void shouldReturnFirstFailureFromZip7() {
        Outcome<Tuple7<Integer, Integer, Integer, Integer, Integer, Integer, Integer>> result =
            Outcome.zip(Outcome.success(1), Outcome.success(2), Outcome.success(3),
                        Outcome.success(4), Outcome.failure(ERR2), Outcome.success(6),
                        Outcome.success(7));
        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<?>) result).cause()).isEqualTo(ERR2);
    }

    @Test
    void shouldZipEightSuccessesIntoTuple8() {
        Outcome<Tuple8<Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer>> result =
            Outcome.zip(Outcome.success(1), Outcome.success(2), Outcome.success(3),
                        Outcome.success(4), Outcome.success(5), Outcome.success(6),
                        Outcome.success(7), Outcome.success(8));
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEqualTo(Tuple.of(1, 2, 3, 4, 5, 6, 7, 8));
    }

    @Test
    void shouldReturnFirstFailureFromZip8() {
        Outcome<Tuple8<Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer>> result =
            Outcome.zip(Outcome.success(1), Outcome.success(2), Outcome.success(3),
                        Outcome.success(4), Outcome.success(5), Outcome.failure(ERR1),
                        Outcome.success(7), Outcome.success(8));
        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<?>) result).cause()).isEqualTo(ERR1);
    }

    // =========================================================================
    // Outcome.sequence
    // =========================================================================

    @Test
    void shouldSequenceAllSuccessOutcomes() {
        Outcome<Seq<String>> result = Outcome.sequence(
            List.of(Outcome.success("a"), Outcome.success("b"), Outcome.success("c")));
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).containsExactly("a", "b", "c");
    }

    @Test
    void shouldReturnFirstFailureFromSequence() {
        Outcome<Seq<String>> result = Outcome.sequence(
            List.of(Outcome.success("a"), Outcome.failure(ERR1), Outcome.failure(ERR2)));
        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<Seq<String>>) result).cause()).isEqualTo(ERR1);
    }

    @Test
    void shouldReturnEmptySeqForEmptySequenceInput() {
        Outcome<Seq<String>> result = Outcome.sequence(List.empty());
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEmpty();
    }

    @Test
    void shouldPreserveOrderInSequenceResult() {
        Outcome<Seq<Integer>> result = Outcome.sequence(
            List.of(Outcome.success(3), Outcome.success(1), Outcome.success(2)));
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).containsExactly(3, 1, 2);
    }

    // =========================================================================
    // Outcome.traverse
    // =========================================================================

    @Test
    void shouldTraverseAndApplyMapper() {
        Outcome<Seq<Integer>> result = Outcome.traverse(
            List.of("1", "2", "3"),
            s -> Outcome.of(() -> Integer.parseInt(s)));
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).containsExactly(1, 2, 3);
    }

    @Test
    void shouldReturnFirstFailureFromTraverse() {
        Outcome<Seq<Integer>> result = Outcome.traverse(
            List.of("1", "bad", "3"),
            s -> {
                try {
                    return Outcome.success(Integer.parseInt(s));
                } catch (NumberFormatException e) {
                    return Outcome.failure(Cause.of(e));
                }
            });
        assertThat(result.isFailure()).isTrue();
    }

    @Test
    void shouldCaptureMapperExceptionInTraverse() {
        Outcome<Seq<Integer>> result = Outcome.traverse(
            List.of("1", "bad", "3"),
            s -> Outcome.of(() -> Integer.parseInt(s)));
        assertThat(result.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Seq<Integer>>) result).cause();
        assertThat(cause).isInstanceOf(Cause.ExceptionalCause.class);
        assertThat(((Cause.ExceptionalCause) cause).throwable())
            .isInstanceOf(NumberFormatException.class);
    }

    @Test
    void shouldCaptureNullOutcomeFromMapperInTraverse() {
        java.util.ArrayList<Integer> mapped = new java.util.ArrayList<>();
        Outcome<Seq<String>> result = Outcome.traverse(List.of(1, 2, 3), i -> {
            mapped.add(i);
            return i == 2 ? null : Outcome.success("v" + i);
        });

        assertThat(result.causeOption().get().exception().get())
            .isInstanceOf(NullPointerException.class).hasMessage("mapper returned null Outcome");
        assertThat(mapped).containsExactly(1, 2);
    }

    @Test
    void shouldReturnEmptySeqForEmptyTraverseInput() {
        Outcome<Seq<Integer>> result = Outcome.traverse(
            List.<String>empty(),
            s -> Outcome.success(Integer.parseInt(s)));
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.get()).isEmpty();
    }

    // =========================================================================
    // AsyncOutcome.zip
    // =========================================================================

    @Test
    void shouldZipTwoAsyncSuccessesIntoTuple() {
        AsyncOutcome<Tuple2<String, Integer>> result = AsyncOutcome.zip(
            AsyncOutcome.success("hello"), AsyncOutcome.success(42));
        assertThat(result.join().isSuccess()).isTrue();
        assertThat(result.join().get()).isEqualTo(Tuple.of("hello", 42));
    }

    @Test
    void shouldReturnFirstFailureWhenAsyncZip2FirstFails() {
        AsyncOutcome<Tuple2<String, Integer>> result = AsyncOutcome.zip(
            AsyncOutcome.failure(ERR1), AsyncOutcome.success(42));
        Outcome<Tuple2<String, Integer>> outcome = result.join();
        assertThat(outcome.isFailure()).isTrue();
        assertThat(((Outcome.Failure<Tuple2<String, Integer>>) outcome).cause()).isEqualTo(ERR1);
    }

    @Test
    void shouldReturnFirstFailureWhenAsyncZip2SecondFails() {
        AsyncOutcome<Tuple2<String, Integer>> result = AsyncOutcome.zip(
            AsyncOutcome.success("hello"), AsyncOutcome.failure(ERR2));
        Outcome<Tuple2<String, Integer>> outcome = result.join();
        assertThat(outcome.isFailure()).isTrue();
        assertThat(((Outcome.Failure<Tuple2<String, Integer>>) outcome).cause()).isEqualTo(ERR2);
    }

    @Test
    void shouldReturnFirstFailureWhenAsyncZip2BothFail() {
        AsyncOutcome<Tuple2<String, Integer>> result = AsyncOutcome.zip(
            AsyncOutcome.failure(ERR1), AsyncOutcome.failure(ERR2));
        Outcome<Tuple2<String, Integer>> outcome = result.join();
        assertThat(outcome.isFailure()).isTrue();
        assertThat(((Outcome.Failure<Tuple2<String, Integer>>) outcome).cause()).isEqualTo(ERR1);
    }

    @Test
    void shouldZipThreeAsyncSuccessesIntoTuple3() {
        AsyncOutcome<Tuple3<String, Integer, Boolean>> result = AsyncOutcome.zip(
            AsyncOutcome.success("a"), AsyncOutcome.success(1), AsyncOutcome.success(true));
        assertThat(result.join().isSuccess()).isTrue();
        assertThat(result.join().get()).isEqualTo(Tuple.of("a", 1, true));
    }

    @Test
    void shouldReturnFirstFailureFromAsyncZip3() {
        AsyncOutcome<Tuple3<String, Integer, Boolean>> result = AsyncOutcome.zip(
            AsyncOutcome.failure(ERR1), AsyncOutcome.success(1), AsyncOutcome.success(true));
        Outcome<Tuple3<String, Integer, Boolean>> outcome = result.join();
        assertThat(outcome.isFailure()).isTrue();
        assertThat(((Outcome.Failure<?>) outcome).cause()).isEqualTo(ERR1);
    }

    @Test
    void shouldZipFourAsyncSuccessesIntoTuple4() {
        AsyncOutcome<Tuple4<Integer, Integer, Integer, Integer>> result = AsyncOutcome.zip(
            AsyncOutcome.success(1), AsyncOutcome.success(2),
            AsyncOutcome.success(3), AsyncOutcome.success(4));
        assertThat(result.join().isSuccess()).isTrue();
        assertThat(result.join().get()).isEqualTo(Tuple.of(1, 2, 3, 4));
    }

    @Test
    void shouldReturnFirstFailureFromAsyncZip4() {
        AsyncOutcome<Tuple4<Integer, Integer, Integer, Integer>> result = AsyncOutcome.zip(
            AsyncOutcome.success(1), AsyncOutcome.failure(ERR2),
            AsyncOutcome.success(3), AsyncOutcome.success(4));
        assertThat(result.join().isFailure()).isTrue();
        assertThat(((Outcome.Failure<?>) result.join()).cause()).isEqualTo(ERR2);
    }

    @Test
    void shouldZipFiveAsyncSuccessesIntoTuple5() {
        AsyncOutcome<Tuple5<Integer, Integer, Integer, Integer, Integer>> result = AsyncOutcome.zip(
            AsyncOutcome.success(1), AsyncOutcome.success(2), AsyncOutcome.success(3),
            AsyncOutcome.success(4), AsyncOutcome.success(5));
        assertThat(result.join().isSuccess()).isTrue();
        assertThat(result.join().get()).isEqualTo(Tuple.of(1, 2, 3, 4, 5));
    }

    @Test
    void shouldReturnFirstFailureFromAsyncZip5() {
        AsyncOutcome<Tuple5<Integer, Integer, Integer, Integer, Integer>> result = AsyncOutcome.zip(
            AsyncOutcome.success(1), AsyncOutcome.success(2), AsyncOutcome.failure(ERR1),
            AsyncOutcome.success(4), AsyncOutcome.success(5));
        assertThat(result.join().isFailure()).isTrue();
        assertThat(((Outcome.Failure<?>) result.join()).cause()).isEqualTo(ERR1);
    }

    @Test
    void shouldZipSixAsyncSuccessesIntoTuple6() {
        AsyncOutcome<Tuple6<Integer, Integer, Integer, Integer, Integer, Integer>> result =
            AsyncOutcome.zip(
                AsyncOutcome.success(1), AsyncOutcome.success(2), AsyncOutcome.success(3),
                AsyncOutcome.success(4), AsyncOutcome.success(5), AsyncOutcome.success(6));
        assertThat(result.join().isSuccess()).isTrue();
        assertThat(result.join().get()).isEqualTo(Tuple.of(1, 2, 3, 4, 5, 6));
    }

    @Test
    void shouldReturnFirstFailureFromAsyncZip6() {
        AsyncOutcome<Tuple6<Integer, Integer, Integer, Integer, Integer, Integer>> result =
            AsyncOutcome.zip(
                AsyncOutcome.success(1), AsyncOutcome.success(2), AsyncOutcome.success(3),
                AsyncOutcome.failure(ERR2), AsyncOutcome.success(5), AsyncOutcome.success(6));
        assertThat(result.join().isFailure()).isTrue();
        assertThat(((Outcome.Failure<?>) result.join()).cause()).isEqualTo(ERR2);
    }

    @Test
    void shouldZipSevenAsyncSuccessesIntoTuple7() {
        AsyncOutcome<Tuple7<Integer, Integer, Integer, Integer, Integer, Integer, Integer>> result =
            AsyncOutcome.zip(
                AsyncOutcome.success(1), AsyncOutcome.success(2), AsyncOutcome.success(3),
                AsyncOutcome.success(4), AsyncOutcome.success(5), AsyncOutcome.success(6),
                AsyncOutcome.success(7));
        assertThat(result.join().isSuccess()).isTrue();
        assertThat(result.join().get()).isEqualTo(Tuple.of(1, 2, 3, 4, 5, 6, 7));
    }

    @Test
    void shouldReturnFirstFailureFromAsyncZip7() {
        AsyncOutcome<Tuple7<Integer, Integer, Integer, Integer, Integer, Integer, Integer>> result =
            AsyncOutcome.zip(
                AsyncOutcome.success(1), AsyncOutcome.success(2), AsyncOutcome.success(3),
                AsyncOutcome.success(4), AsyncOutcome.failure(ERR1), AsyncOutcome.success(6),
                AsyncOutcome.success(7));
        assertThat(result.join().isFailure()).isTrue();
        assertThat(((Outcome.Failure<?>) result.join()).cause()).isEqualTo(ERR1);
    }

    @Test
    void shouldZipEightAsyncSuccessesIntoTuple8() {
        AsyncOutcome<Tuple8<Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer>> result =
            AsyncOutcome.zip(
                AsyncOutcome.success(1), AsyncOutcome.success(2), AsyncOutcome.success(3),
                AsyncOutcome.success(4), AsyncOutcome.success(5), AsyncOutcome.success(6),
                AsyncOutcome.success(7), AsyncOutcome.success(8));
        assertThat(result.join().isSuccess()).isTrue();
        assertThat(result.join().get()).isEqualTo(Tuple.of(1, 2, 3, 4, 5, 6, 7, 8));
    }

    @Test
    void shouldReturnFirstFailureFromAsyncZip8() {
        AsyncOutcome<Tuple8<Integer, Integer, Integer, Integer, Integer, Integer, Integer, Integer>> result =
            AsyncOutcome.zip(
                AsyncOutcome.success(1), AsyncOutcome.success(2), AsyncOutcome.success(3),
                AsyncOutcome.success(4), AsyncOutcome.success(5), AsyncOutcome.failure(ERR2),
                AsyncOutcome.success(7), AsyncOutcome.success(8));
        assertThat(result.join().isFailure()).isTrue();
        assertThat(((Outcome.Failure<?>) result.join()).cause()).isEqualTo(ERR2);
    }

    // =========================================================================
    // AsyncOutcome.sequence
    // =========================================================================

    @Test
    void shouldSequenceAllSuccessAsyncOutcomes() {
        AsyncOutcome<Seq<String>> result = AsyncOutcome.sequence(
            List.of(AsyncOutcome.success("a"), AsyncOutcome.success("b"),
                    AsyncOutcome.success("c")));
        assertThat(result.join().isSuccess()).isTrue();
        assertThat(result.join().get()).containsExactly("a", "b", "c");
    }

    @Test
    void shouldReturnFirstFailureFromAsyncSequence() {
        AsyncOutcome<Seq<String>> result = AsyncOutcome.sequence(
            List.of(AsyncOutcome.success("a"), AsyncOutcome.failure(ERR1),
                    AsyncOutcome.failure(ERR2)));
        Outcome<Seq<String>> outcome = result.join();
        assertThat(outcome.isFailure()).isTrue();
        assertThat(((Outcome.Failure<Seq<String>>) outcome).cause()).isEqualTo(ERR1);
    }

    @Test
    void shouldReturnEmptySeqForEmptyAsyncSequenceInput() {
        AsyncOutcome<Seq<String>> result = AsyncOutcome.sequence(List.empty());
        assertThat(result.join().isSuccess()).isTrue();
        assertThat(result.join().get()).isEmpty();
    }

    // =========================================================================
    // AsyncOutcome.traverse
    // =========================================================================

    @Test
    void shouldTraverseAndApplyAsyncMapper() {
        AsyncOutcome<Seq<Integer>> result = AsyncOutcome.traverse(
            List.of("1", "2", "3"),
            s -> Outcome.of(() -> Integer.parseInt(s)).toAsync(DIRECT));
        assertThat(result.join().isSuccess()).isTrue();
        assertThat(result.join().get()).containsExactly(1, 2, 3);
    }

    @Test
    void shouldReturnFirstFailureFromAsyncTraverse() {
        AsyncOutcome<Seq<Integer>> result = AsyncOutcome.traverse(
            List.of("1", "bad", "3"),
            s -> Outcome.of(() -> Integer.parseInt(s)).toAsync(DIRECT));
        Outcome<Seq<Integer>> outcome = result.join();
        assertThat(outcome.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Seq<Integer>>) outcome).cause();
        assertThat(cause).isInstanceOf(Cause.ExceptionalCause.class);
        assertThat(((Cause.ExceptionalCause) cause).throwable())
            .isInstanceOf(NumberFormatException.class);
    }

    @Test
    void shouldCaptureMapperExceptionInAsyncTraverse() {
        AsyncOutcome<Seq<Integer>> result = AsyncOutcome.traverse(
            List.of("ok", "throws"),
            s -> {
                if ("throws".equals(s)) throw new RuntimeException("mapper-boom");
                return AsyncOutcome.success(s.length());
            });
        Outcome<Seq<Integer>> outcome = result.join();
        assertThat(outcome.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Seq<Integer>>) outcome).cause();
        assertThat(cause).isInstanceOf(Cause.ExceptionalCause.class);
        assertThat(((Cause.ExceptionalCause) cause).throwable())
            .isInstanceOf(RuntimeException.class)
            .hasMessage("mapper-boom");
    }

    @Test
    void shouldReturnEmptySeqForEmptyAsyncTraverseInput() {
        AsyncOutcome<Seq<Integer>> result = AsyncOutcome.traverse(
            List.<String>empty(),
            s -> Outcome.of(() -> Integer.parseInt(s)).toAsync(DIRECT));
        assertThat(result.join().isSuccess()).isTrue();
        assertThat(result.join().get()).isEmpty();
    }

    // =========================================================================
    // AsyncOutcome.firstSuccess
    // =========================================================================

    @Test
    void shouldReturnFirstSuccessFromRace() {
        AsyncOutcome<String> result = AsyncOutcome.firstSuccess(
            AsyncOutcome.success("first"),
            AsyncOutcome.success("second"));
        assertThat(result.join().isSuccess()).isTrue();
        assertThat(result.join().get()).isEqualTo("first");
    }

    @Test
    void shouldReturnSuccessWhenSomeFailFirst() {
        AsyncOutcome<String> result = AsyncOutcome.firstSuccess(
            AsyncOutcome.failure(ERR1),
            AsyncOutcome.success("ok"),
            AsyncOutcome.failure(ERR2));
        assertThat(result.join().isSuccess()).isTrue();
        assertThat(result.join().get()).isEqualTo("ok");
    }

    @Test
    void shouldAccumulateAllCausesWhenFirstSuccessAllFail() {
        AsyncOutcome<String> result = AsyncOutcome.firstSuccess(
            AsyncOutcome.failure(ERR1),
            AsyncOutcome.failure(ERR2));
        Outcome<String> outcome = result.join();
        assertThat(outcome.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<String>) outcome).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).containsExactlyInAnyOrder(ERR1, ERR2);
    }

    @Test
    void shouldReturnSingleCauseWhenOnlyOneInputFailsInFirstSuccess() {
        AsyncOutcome<String> result = AsyncOutcome.firstSuccess(
            AsyncOutcome.failure(ERR1));
        Outcome<String> outcome = result.join();
        assertThat(outcome.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<String>) outcome).cause();
        assertThat(cause).isNotInstanceOf(CompositeCause.class);
        assertThat(cause).isEqualTo(ERR1);
    }

    // =========================================================================
    // AsyncOutcome.any
    // =========================================================================

    @Test
    void shouldReturnFirstCompletionFromAnyOnSuccess() {
        AsyncOutcome<String> result = AsyncOutcome.any(
            AsyncOutcome.success("first"),
            AsyncOutcome.success("second"));
        assertThat(result.join().isSuccess()).isTrue();
        assertThat(result.join().get()).isEqualTo("first");
    }

    @Test
    void shouldReturnFirstCompletionFromAnyOnFailure() {
        AsyncOutcome<String> result = AsyncOutcome.any(
            AsyncOutcome.failure(ERR1),
            AsyncOutcome.success("second"));
        Outcome<String> outcome = result.join();
        assertThat(outcome.isFailure()).isTrue();
        assertThat(((Outcome.Failure<String>) outcome).cause()).isEqualTo(ERR1);
    }

    // =========================================================================
    // Race combinator validation
    // =========================================================================

    @Test
    void shouldRejectNullArrayInFirstSuccess() {
        assertThatThrownBy(() -> AsyncOutcome.firstSuccess((AsyncOutcome<String>[]) null))
            .isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldRejectEmptyArrayInFirstSuccess() {
        assertThatThrownBy(() -> AsyncOutcome.firstSuccess())
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectNullElementInFirstSuccess() {
        assertThatThrownBy(() -> AsyncOutcome.firstSuccess(AsyncOutcome.success("a"), null))
            .isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldRejectNullArrayInAny() {
        assertThatThrownBy(() -> AsyncOutcome.any((AsyncOutcome<String>[]) null))
            .isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldRejectEmptyArrayInAny() {
        assertThatThrownBy(() -> AsyncOutcome.any())
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectNullElementInAny() {
        assertThatThrownBy(() -> AsyncOutcome.any(AsyncOutcome.success("a"), null))
            .isInstanceOf(NullPointerException.class);
    }
}
