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

import static org.assertj.core.api.Assertions.assertThat;

class AccumulatingCombinatorTest {

    private static final Cause ERR1 = Cause.of("e1");
    private static final Cause ERR2 = Cause.of("e2");
    private static final Cause ERR3 = Cause.of("e3");

    // =========================================================================
    // Outcome.zipAccumulating — 2-arg
    // =========================================================================

    @Test
    void shouldZipAccumulating2SuccessIntoTuple() {
        Outcome<Tuple2<String, Integer>> result = Outcome.zipAccumulating(
            Outcome.success("hello"), Outcome.success(42));
        assertThat(result.isSuccess()).isTrue();
        assertThat(((Outcome.Success<Tuple2<String, Integer>>) result).value())
            .isEqualTo(Tuple.of("hello", 42));
    }

    @Test
    void shouldReturnSingleFailureWhenZipAccumulating2FirstFails() {
        Outcome<Tuple2<String, Integer>> result = Outcome.zipAccumulating(
            Outcome.failure(ERR1), Outcome.success(42));
        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<Tuple2<String, Integer>>) result).cause()).isEqualTo(ERR1);
        assertThat(((Outcome.Failure<Tuple2<String, Integer>>) result).cause()).isNotInstanceOf(CompositeCause.class);
    }

    @Test
    void shouldReturnSingleFailureWhenZipAccumulating2SecondFails() {
        Outcome<Tuple2<String, Integer>> result = Outcome.zipAccumulating(
            Outcome.success("hello"), Outcome.failure(ERR2));
        assertThat(result.isFailure()).isTrue();
        assertThat(((Outcome.Failure<Tuple2<String, Integer>>) result).cause()).isEqualTo(ERR2);
        assertThat(((Outcome.Failure<Tuple2<String, Integer>>) result).cause()).isNotInstanceOf(CompositeCause.class);
    }

    @Test
    void shouldCollectBothErrorsWhenZipAccumulating2BothFail() {
        Outcome<Tuple2<String, Integer>> result = Outcome.zipAccumulating(
            Outcome.failure(ERR1), Outcome.failure(ERR2));
        assertThat(result.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Tuple2<String, Integer>>) result).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).containsExactly(ERR1, ERR2);
    }

    // =========================================================================
    // Outcome.zipAccumulating — 3-arg
    // =========================================================================

    @Test
    void shouldZipAccumulating3SuccessIntoTuple() {
        Outcome<Tuple3<String, Integer, Boolean>> result = Outcome.zipAccumulating(
            Outcome.success("a"), Outcome.success(1), Outcome.success(true));
        assertThat(result.isSuccess()).isTrue();
        assertThat(((Outcome.Success<Tuple3<String, Integer, Boolean>>) result).value())
            .isEqualTo(Tuple.of("a", 1, true));
    }

    @Test
    void shouldCollectAllErrorsWhenZipAccumulating3AllFail() {
        Outcome<Tuple3<String, Integer, Boolean>> result = Outcome.zipAccumulating(
            Outcome.failure(ERR1), Outcome.failure(ERR2), Outcome.failure(ERR3));
        assertThat(result.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Tuple3<String, Integer, Boolean>>) result).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).containsExactly(ERR1, ERR2, ERR3);
    }

    // =========================================================================
    // Outcome.zipAccumulating — 4-arg
    // =========================================================================

    @Test
    void shouldZipAccumulating4SuccessIntoTuple() {
        Outcome<Tuple4<String, Integer, Boolean, Long>> result = Outcome.zipAccumulating(
            Outcome.success("a"), Outcome.success(1), Outcome.success(true), Outcome.success(10L));
        assertThat(result.isSuccess()).isTrue();
    }

    @Test
    void shouldCollectAllErrorsWhenZipAccumulating4AllFail() {
        Cause err4 = Cause.of("e4");
        Outcome<Tuple4<String, Integer, Boolean, Long>> result = Outcome.zipAccumulating(
            Outcome.failure(ERR1), Outcome.failure(ERR2),
            Outcome.failure(ERR3), Outcome.failure(err4));
        assertThat(result.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Tuple4<String, Integer, Boolean, Long>>) result).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).hasSize(4);
    }

    // =========================================================================
    // Outcome.zipAccumulating — 5-arg
    // =========================================================================

    @Test
    void shouldZipAccumulating5SuccessIntoTuple() {
        Outcome<Tuple5<String, String, String, String, String>> result = Outcome.zipAccumulating(
            Outcome.success("a"), Outcome.success("b"), Outcome.success("c"),
            Outcome.success("d"), Outcome.success("e"));
        assertThat(result.isSuccess()).isTrue();
    }

    @Test
    void shouldCollectAllErrorsWhenZipAccumulating5AllFail() {
        Cause err4 = Cause.of("e4");
        Cause err5 = Cause.of("e5");
        Outcome<Tuple5<String, String, String, String, String>> result = Outcome.zipAccumulating(
            Outcome.failure(ERR1), Outcome.failure(ERR2), Outcome.failure(ERR3),
            Outcome.failure(err4), Outcome.failure(err5));
        assertThat(result.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Tuple5<String, String, String, String, String>>) result).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).hasSize(5);
    }

    // =========================================================================
    // Outcome.zipAccumulating — 6-arg
    // =========================================================================

    @Test
    void shouldZipAccumulating6SuccessIntoTuple() {
        Outcome<Tuple6<String, String, String, String, String, String>> result = Outcome.zipAccumulating(
            Outcome.success("a"), Outcome.success("b"), Outcome.success("c"),
            Outcome.success("d"), Outcome.success("e"), Outcome.success("f"));
        assertThat(result.isSuccess()).isTrue();
    }

    @Test
    void shouldCollectAllErrorsWhenZipAccumulating6AllFail() {
        Outcome<Tuple6<String, String, String, String, String, String>> result = Outcome.zipAccumulating(
            Outcome.failure(ERR1), Outcome.failure(ERR2), Outcome.failure(ERR3),
            Outcome.failure(Cause.of("e4")), Outcome.failure(Cause.of("e5")), Outcome.failure(Cause.of("e6")));
        assertThat(result.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Tuple6<String, String, String, String, String, String>>) result).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).hasSize(6);
    }

    // =========================================================================
    // Outcome.zipAccumulating — 7-arg
    // =========================================================================

    @Test
    void shouldZipAccumulating7SuccessIntoTuple() {
        Outcome<Tuple7<String, String, String, String, String, String, String>> result = Outcome.zipAccumulating(
            Outcome.success("a"), Outcome.success("b"), Outcome.success("c"),
            Outcome.success("d"), Outcome.success("e"), Outcome.success("f"), Outcome.success("g"));
        assertThat(result.isSuccess()).isTrue();
    }

    @Test
    void shouldCollectAllErrorsWhenZipAccumulating7AllFail() {
        Outcome<Tuple7<String, String, String, String, String, String, String>> result = Outcome.zipAccumulating(
            Outcome.failure(ERR1), Outcome.failure(ERR2), Outcome.failure(ERR3),
            Outcome.failure(Cause.of("e4")), Outcome.failure(Cause.of("e5")),
            Outcome.failure(Cause.of("e6")), Outcome.failure(Cause.of("e7")));
        assertThat(result.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Tuple7<String, String, String, String, String, String, String>>) result).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).hasSize(7);
    }

    // =========================================================================
    // Outcome.zipAccumulating — 8-arg
    // =========================================================================

    @Test
    void shouldZipAccumulating8SuccessIntoTuple() {
        Outcome<Tuple8<String, String, String, String, String, String, String, String>> result = Outcome.zipAccumulating(
            Outcome.success("a"), Outcome.success("b"), Outcome.success("c"),
            Outcome.success("d"), Outcome.success("e"), Outcome.success("f"),
            Outcome.success("g"), Outcome.success("h"));
        assertThat(result.isSuccess()).isTrue();
    }

    @Test
    void shouldCollectAllErrorsWhenZipAccumulating8AllFail() {
        Outcome<Tuple8<String, String, String, String, String, String, String, String>> result = Outcome.zipAccumulating(
            Outcome.failure(ERR1), Outcome.failure(ERR2), Outcome.failure(ERR3),
            Outcome.failure(Cause.of("e4")), Outcome.failure(Cause.of("e5")),
            Outcome.failure(Cause.of("e6")), Outcome.failure(Cause.of("e7")),
            Outcome.failure(Cause.of("e8")));
        assertThat(result.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Tuple8<String, String, String, String, String, String, String, String>>) result).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).hasSize(8);
    }

    // =========================================================================
    // Outcome.sequenceAccumulating
    // =========================================================================

    @Test
    void shouldSequenceAccumulatingAllSuccess() {
        Outcome<Seq<String>> result = Outcome.sequenceAccumulating(List.of(
            Outcome.success("a"), Outcome.success("b"), Outcome.success("c")));
        assertThat(result.isSuccess()).isTrue();
        assertThat(((Outcome.Success<Seq<String>>) result).value()).containsExactly("a", "b", "c");
    }

    @Test
    void shouldCollectAllErrorsFromSequenceAccumulating() {
        Outcome<Seq<String>> result = Outcome.sequenceAccumulating(List.of(
            Outcome.failure(ERR1), Outcome.failure(ERR2), Outcome.failure(ERR3)));
        assertThat(result.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Seq<String>>) result).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).containsExactly(ERR1, ERR2, ERR3);
    }

    @Test
    void shouldReturnMixedResultFromSequenceAccumulating() {
        // When some succeed and some fail — only errors collected
        Outcome<Seq<String>> result = Outcome.sequenceAccumulating(List.of(
            Outcome.success("a"), Outcome.failure(ERR1), Outcome.success("b"), Outcome.failure(ERR2)));
        assertThat(result.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Seq<String>>) result).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).containsExactly(ERR1, ERR2);
    }

    @Test
    void shouldReturnEmptySeqForEmptySequenceAccumulatingInput() {
        Outcome<Seq<String>> result = Outcome.sequenceAccumulating(List.empty());
        assertThat(result.isSuccess()).isTrue();
        assertThat(((Outcome.Success<Seq<String>>) result).value()).isEmpty();
    }

    @Test
    void shouldPreserveOrderInSequenceAccumulating() {
        Outcome<Seq<Integer>> result = Outcome.sequenceAccumulating(List.of(
            Outcome.success(3), Outcome.success(1), Outcome.success(2)));
        assertThat(result.isSuccess()).isTrue();
        assertThat(((Outcome.Success<Seq<Integer>>) result).value()).containsExactly(3, 1, 2);
    }

    // =========================================================================
    // Outcome.traverseAccumulating
    // =========================================================================

    @Test
    void shouldTraverseAccumulatingAllSuccess() {
        Outcome<Seq<Integer>> result = Outcome.traverseAccumulating(
            List.of("1", "2", "3"),
            s -> Outcome.success(Integer.parseInt(s)));
        assertThat(result.isSuccess()).isTrue();
        assertThat(((Outcome.Success<Seq<Integer>>) result).value()).containsExactly(1, 2, 3);
    }

    @Test
    void shouldCollectAllErrorsFromTraverseAccumulating() {
        Outcome<Seq<Integer>> result = Outcome.traverseAccumulating(
            List.of("bad1", "bad2"),
            s -> Outcome.failure(Cause.of(s)));
        assertThat(result.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Seq<Integer>>) result).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).hasSize(2);
    }

    @Test
    void shouldCaptureAllMapperExceptionsInTraverseAccumulating() {
        Outcome<Seq<Integer>> result = Outcome.traverseAccumulating(
            List.of("1", "bad1", "bad2"),
            s -> Outcome.of(() -> Integer.parseInt(s)));
        assertThat(result.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Seq<Integer>>) result).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).hasSize(2);
    }

    @Test
    void shouldReturnEmptySeqForEmptyTraverseAccumulatingInput() {
        Outcome<Seq<Integer>> result = Outcome.traverseAccumulating(
            List.empty(),
            s -> Outcome.success(42));
        assertThat(result.isSuccess()).isTrue();
        assertThat(((Outcome.Success<Seq<Integer>>) result).value()).isEmpty();
    }

    @Test
    void shouldMixSuccessAndExceptionInTraverseAccumulating() {
        Outcome<Seq<Integer>> result = Outcome.traverseAccumulating(
            List.of("1", "bad", "3"),
            s -> Outcome.of(() -> Integer.parseInt(s)));
        // "1" and "3" succeed, "bad" throws — error collected
        assertThat(result.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Seq<Integer>>) result).cause();
        // single exception — Cause.all returns single cause directly
        assertThat(cause).isNotInstanceOf(CompositeCause.class);
    }

    // =========================================================================
    // AsyncOutcome.zipAccumulating — 2-arg
    // =========================================================================

    @Test
    void shouldZipAccumulating2AsyncSuccessIntoTuple() {
        AsyncOutcome<Tuple2<String, Integer>> result = AsyncOutcome.zipAccumulating(
            AsyncOutcome.success("hello"), AsyncOutcome.success(42));
        Outcome<Tuple2<String, Integer>> resolved = result.join();
        assertThat(resolved.isSuccess()).isTrue();
        assertThat(((Outcome.Success<Tuple2<String, Integer>>) resolved).value())
            .isEqualTo(Tuple.of("hello", 42));
    }

    @Test
    void shouldReturnSingleFailureWhenAsyncZipAccumulating2FirstFails() {
        AsyncOutcome<Tuple2<String, Integer>> result = AsyncOutcome.zipAccumulating(
            AsyncOutcome.failure(ERR1), AsyncOutcome.success(42));
        Outcome<Tuple2<String, Integer>> resolved = result.join();
        assertThat(resolved.isFailure()).isTrue();
        assertThat(((Outcome.Failure<Tuple2<String, Integer>>) resolved).cause()).isEqualTo(ERR1);
        assertThat(((Outcome.Failure<Tuple2<String, Integer>>) resolved).cause()).isNotInstanceOf(CompositeCause.class);
    }

    @Test
    void shouldReturnSingleFailureWhenAsyncZipAccumulating2SecondFails() {
        AsyncOutcome<Tuple2<String, Integer>> result = AsyncOutcome.zipAccumulating(
            AsyncOutcome.success("hello"), AsyncOutcome.<Integer>failure(ERR2));
        Outcome<Tuple2<String, Integer>> resolved = result.join();
        assertThat(resolved.isFailure()).isTrue();
        assertThat(((Outcome.Failure<Tuple2<String, Integer>>) resolved).cause()).isEqualTo(ERR2);
        assertThat(((Outcome.Failure<Tuple2<String, Integer>>) resolved).cause()).isNotInstanceOf(CompositeCause.class);
    }

    @Test
    void shouldCollectBothErrorsWhenAsyncZipAccumulating2BothFail() {
        AsyncOutcome<Tuple2<String, Integer>> result = AsyncOutcome.zipAccumulating(
            AsyncOutcome.failure(ERR1), AsyncOutcome.failure(ERR2));
        Outcome<Tuple2<String, Integer>> resolved = result.join();
        assertThat(resolved.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Tuple2<String, Integer>>) resolved).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).containsExactly(ERR1, ERR2);
    }

    // =========================================================================
    // AsyncOutcome.zipAccumulating — 3-arg
    // =========================================================================

    @Test
    void shouldZipAccumulating3AsyncSuccessIntoTuple() {
        AsyncOutcome<Tuple3<String, Integer, Boolean>> result = AsyncOutcome.zipAccumulating(
            AsyncOutcome.success("a"), AsyncOutcome.success(1), AsyncOutcome.success(true));
        assertThat(result.join().isSuccess()).isTrue();
    }

    @Test
    void shouldCollectAllErrorsWhenAsyncZipAccumulating3AllFail() {
        AsyncOutcome<Tuple3<String, Integer, Boolean>> result = AsyncOutcome.zipAccumulating(
            AsyncOutcome.failure(ERR1), AsyncOutcome.failure(ERR2), AsyncOutcome.failure(ERR3));
        Outcome<Tuple3<String, Integer, Boolean>> resolved = result.join();
        assertThat(resolved.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Tuple3<String, Integer, Boolean>>) resolved).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).hasSize(3);
    }

    // =========================================================================
    // AsyncOutcome.zipAccumulating — 4-arg
    // =========================================================================

    @Test
    void shouldZipAccumulating4AsyncSuccessIntoTuple() {
        AsyncOutcome<Tuple4<String, String, String, String>> result = AsyncOutcome.zipAccumulating(
            AsyncOutcome.success("a"), AsyncOutcome.success("b"),
            AsyncOutcome.success("c"), AsyncOutcome.success("d"));
        assertThat(result.join().isSuccess()).isTrue();
    }

    @Test
    void shouldCollectAllErrorsWhenAsyncZipAccumulating4AllFail() {
        AsyncOutcome<Tuple4<String, String, String, String>> result = AsyncOutcome.zipAccumulating(
            AsyncOutcome.failure(ERR1), AsyncOutcome.failure(ERR2),
            AsyncOutcome.failure(ERR3), AsyncOutcome.failure(Cause.of("e4")));
        Outcome<Tuple4<String, String, String, String>> resolved = result.join();
        assertThat(resolved.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Tuple4<String, String, String, String>>) resolved).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).hasSize(4);
    }

    // =========================================================================
    // AsyncOutcome.zipAccumulating — 5-arg
    // =========================================================================

    @Test
    void shouldZipAccumulating5AsyncSuccessIntoTuple() {
        AsyncOutcome<Tuple5<String, String, String, String, String>> result = AsyncOutcome.zipAccumulating(
            AsyncOutcome.success("a"), AsyncOutcome.success("b"), AsyncOutcome.success("c"),
            AsyncOutcome.success("d"), AsyncOutcome.success("e"));
        assertThat(result.join().isSuccess()).isTrue();
    }

    @Test
    void shouldCollectAllErrorsWhenAsyncZipAccumulating5AllFail() {
        AsyncOutcome<Tuple5<String, String, String, String, String>> result = AsyncOutcome.zipAccumulating(
            AsyncOutcome.failure(ERR1), AsyncOutcome.failure(ERR2), AsyncOutcome.failure(ERR3),
            AsyncOutcome.failure(Cause.of("e4")), AsyncOutcome.failure(Cause.of("e5")));
        Outcome<Tuple5<String, String, String, String, String>> resolved = result.join();
        assertThat(resolved.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Tuple5<String, String, String, String, String>>) resolved).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).hasSize(5);
    }

    // =========================================================================
    // AsyncOutcome.zipAccumulating — 6-arg
    // =========================================================================

    @Test
    void shouldZipAccumulating6AsyncSuccessIntoTuple() {
        AsyncOutcome<Tuple6<String, String, String, String, String, String>> result = AsyncOutcome.zipAccumulating(
            AsyncOutcome.success("a"), AsyncOutcome.success("b"), AsyncOutcome.success("c"),
            AsyncOutcome.success("d"), AsyncOutcome.success("e"), AsyncOutcome.success("f"));
        assertThat(result.join().isSuccess()).isTrue();
    }

    @Test
    void shouldCollectAllErrorsWhenAsyncZipAccumulating6AllFail() {
        AsyncOutcome<Tuple6<String, String, String, String, String, String>> result = AsyncOutcome.zipAccumulating(
            AsyncOutcome.failure(ERR1), AsyncOutcome.failure(ERR2), AsyncOutcome.failure(ERR3),
            AsyncOutcome.failure(Cause.of("e4")), AsyncOutcome.failure(Cause.of("e5")),
            AsyncOutcome.failure(Cause.of("e6")));
        Outcome<Tuple6<String, String, String, String, String, String>> resolved = result.join();
        assertThat(resolved.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Tuple6<String, String, String, String, String, String>>) resolved).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).hasSize(6);
    }

    // =========================================================================
    // AsyncOutcome.zipAccumulating — 7-arg
    // =========================================================================

    @Test
    void shouldZipAccumulating7AsyncSuccessIntoTuple() {
        AsyncOutcome<Tuple7<String, String, String, String, String, String, String>> result = AsyncOutcome.zipAccumulating(
            AsyncOutcome.success("a"), AsyncOutcome.success("b"), AsyncOutcome.success("c"),
            AsyncOutcome.success("d"), AsyncOutcome.success("e"), AsyncOutcome.success("f"),
            AsyncOutcome.success("g"));
        assertThat(result.join().isSuccess()).isTrue();
    }

    @Test
    void shouldCollectAllErrorsWhenAsyncZipAccumulating7AllFail() {
        AsyncOutcome<Tuple7<String, String, String, String, String, String, String>> result = AsyncOutcome.zipAccumulating(
            AsyncOutcome.failure(ERR1), AsyncOutcome.failure(ERR2), AsyncOutcome.failure(ERR3),
            AsyncOutcome.failure(Cause.of("e4")), AsyncOutcome.failure(Cause.of("e5")),
            AsyncOutcome.failure(Cause.of("e6")), AsyncOutcome.failure(Cause.of("e7")));
        Outcome<Tuple7<String, String, String, String, String, String, String>> resolved = result.join();
        assertThat(resolved.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Tuple7<String, String, String, String, String, String, String>>) resolved).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).hasSize(7);
    }

    // =========================================================================
    // AsyncOutcome.zipAccumulating — 8-arg
    // =========================================================================

    @Test
    void shouldZipAccumulating8AsyncSuccessIntoTuple() {
        AsyncOutcome<Tuple8<String, String, String, String, String, String, String, String>> result = AsyncOutcome.zipAccumulating(
            AsyncOutcome.success("a"), AsyncOutcome.success("b"), AsyncOutcome.success("c"),
            AsyncOutcome.success("d"), AsyncOutcome.success("e"), AsyncOutcome.success("f"),
            AsyncOutcome.success("g"), AsyncOutcome.success("h"));
        assertThat(result.join().isSuccess()).isTrue();
    }

    @Test
    void shouldCollectAllErrorsWhenAsyncZipAccumulating8AllFail() {
        AsyncOutcome<Tuple8<String, String, String, String, String, String, String, String>> result = AsyncOutcome.zipAccumulating(
            AsyncOutcome.failure(ERR1), AsyncOutcome.failure(ERR2), AsyncOutcome.failure(ERR3),
            AsyncOutcome.failure(Cause.of("e4")), AsyncOutcome.failure(Cause.of("e5")),
            AsyncOutcome.failure(Cause.of("e6")), AsyncOutcome.failure(Cause.of("e7")),
            AsyncOutcome.failure(Cause.of("e8")));
        Outcome<Tuple8<String, String, String, String, String, String, String, String>> resolved = result.join();
        assertThat(resolved.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Tuple8<String, String, String, String, String, String, String, String>>) resolved).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).hasSize(8);
    }

    // =========================================================================
    // AsyncOutcome.sequenceAccumulating
    // =========================================================================

    @Test
    void shouldSequenceAccumulatingAllAsyncSuccess() {
        AsyncOutcome<Seq<String>> result = AsyncOutcome.sequenceAccumulating(List.of(
            AsyncOutcome.success("a"), AsyncOutcome.success("b"), AsyncOutcome.success("c")));
        Outcome<Seq<String>> resolved = result.join();
        assertThat(resolved.isSuccess()).isTrue();
        assertThat(((Outcome.Success<Seq<String>>) resolved).value()).containsExactly("a", "b", "c");
    }

    @Test
    void shouldCollectAllErrorsFromAsyncSequenceAccumulating() {
        AsyncOutcome<Seq<String>> result = AsyncOutcome.sequenceAccumulating(List.of(
            AsyncOutcome.failure(ERR1), AsyncOutcome.failure(ERR2), AsyncOutcome.failure(ERR3)));
        Outcome<Seq<String>> resolved = result.join();
        assertThat(resolved.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Seq<String>>) resolved).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).containsExactly(ERR1, ERR2, ERR3);
    }

    @Test
    void shouldCollectOnlyFailuresFromMixedAsyncSequenceAccumulating() {
        AsyncOutcome<Seq<String>> result = AsyncOutcome.sequenceAccumulating(List.of(
            AsyncOutcome.success("ok"), AsyncOutcome.<String>failure(ERR1),
            AsyncOutcome.success("also ok"), AsyncOutcome.<String>failure(ERR2)));
        Outcome<Seq<String>> resolved = result.join();
        assertThat(resolved.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Seq<String>>) resolved).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).containsExactly(ERR1, ERR2);
    }

    @Test
    void shouldReturnEmptySeqForEmptyAsyncSequenceAccumulatingInput() {
        AsyncOutcome<Seq<String>> result = AsyncOutcome.sequenceAccumulating(List.empty());
        Outcome<Seq<String>> resolved = result.join();
        assertThat(resolved.isSuccess()).isTrue();
        assertThat(((Outcome.Success<Seq<String>>) resolved).value()).isEmpty();
    }

    // =========================================================================
    // AsyncOutcome.traverseAccumulating
    // =========================================================================

    @Test
    void shouldTraverseAccumulatingAllAsyncSuccess() {
        AsyncOutcome<Seq<Integer>> result = AsyncOutcome.traverseAccumulating(
            List.of("1", "2", "3"),
            s -> AsyncOutcome.success(Integer.parseInt(s)));
        Outcome<Seq<Integer>> resolved = result.join();
        assertThat(resolved.isSuccess()).isTrue();
        assertThat(((Outcome.Success<Seq<Integer>>) resolved).value()).containsExactly(1, 2, 3);
    }

    @Test
    void shouldCollectAllErrorsFromAsyncTraverseAccumulating() {
        AsyncOutcome<Seq<Integer>> result = AsyncOutcome.traverseAccumulating(
            List.of("bad1", "bad2"),
            s -> AsyncOutcome.failure(Cause.of(s)));
        Outcome<Seq<Integer>> resolved = result.join();
        assertThat(resolved.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Seq<Integer>>) resolved).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).hasSize(2);
    }

    @Test
    void shouldCaptureAllMapperExceptionsInAsyncTraverseAccumulating() {
        AsyncOutcome<Seq<Integer>> result = AsyncOutcome.traverseAccumulating(
            List.of("1", "bad1", "bad2"),
            s -> {
                int val = Integer.parseInt(s); // throws for "bad1", "bad2"
                return AsyncOutcome.success(val);
            });
        Outcome<Seq<Integer>> resolved = result.join();
        assertThat(resolved.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Seq<Integer>>) resolved).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).hasSize(2);
    }

    @Test
    void shouldMixMapperExceptionAndAsyncFailureInAsyncTraverseAccumulating() {
        AsyncOutcome<Seq<String>> result = AsyncOutcome.traverseAccumulating(
            List.of("ok", "throw", "async-fail"),
            s -> {
                if ("throw".equals(s)) throw new RuntimeException("boom");
                if ("async-fail".equals(s)) return AsyncOutcome.<String>failure(Cause.of("mapped-fail"));
                return AsyncOutcome.success(s);
            });
        Outcome<Seq<String>> resolved = result.join();
        assertThat(resolved.isFailure()).isTrue();
        Cause cause = ((Outcome.Failure<Seq<String>>) resolved).cause();
        assertThat(cause).isInstanceOf(CompositeCause.class);
        assertThat(((CompositeCause) cause).causes()).hasSize(2);
    }

    @Test
    void shouldReturnEmptySeqForEmptyAsyncTraverseAccumulatingInput() {
        AsyncOutcome<Seq<Integer>> result = AsyncOutcome.traverseAccumulating(
            List.empty(),
            s -> AsyncOutcome.success(42));
        Outcome<Seq<Integer>> resolved = result.join();
        assertThat(resolved.isSuccess()).isTrue();
        assertThat(((Outcome.Success<Seq<Integer>>) resolved).value()).isEmpty();
    }
}
