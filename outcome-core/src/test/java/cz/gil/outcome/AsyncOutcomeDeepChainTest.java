package cz.gil.outcome;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import io.vavr.collection.List;
import io.vavr.collection.Seq;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A long chain of combinators built on a pending input completes once the input does. A combinator
 * that completes its result from a callback recurses once per level and overflows the stack.
 */
@Timeout(value = 120, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class AsyncOutcomeDeepChainTest {

    private static final int DEPTH = 50_000;
    private static final Duration WAIT = Duration.ofSeconds(5);
    private static final Cause ERR = Cause.of("head failed");

    private static Arguments step(String name, UnaryOperator<AsyncOutcome<Integer>> step) {
        return arguments(name, step);
    }

    private static AsyncOutcome<Integer> pending() {
        return AsyncOutcome.<Integer>promise().outcome();
    }

    static Stream<Arguments> steps() {
        return Stream.of(
            step("zip", a -> AsyncOutcome.zip(a, AsyncOutcome.success(1)).map(t -> t._1)),
            step("sequence", a -> AsyncOutcome.sequence(List.of(a)).map(Seq::head)),
            step("traverse", a -> AsyncOutcome.traverse(List.of(a), x -> x).map(Seq::head)),
            step("any", a -> AsyncOutcome.any(a, pending())),
            step("firstSuccess", a -> AsyncOutcome.firstSuccess(a)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("steps")
    void shouldCompleteADeepChainWhenTheHeadSucceeds(String name, UnaryOperator<AsyncOutcome<Integer>> step) {
        AsyncOutcome.Promise<Integer> head = AsyncOutcome.promise();
        AsyncOutcome<Integer> last = chain(head.outcome(), step);

        head.succeed(7);

        assertThat(last.join(WAIT)).isEqualTo(Outcome.success(7));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("steps")
    void shouldCompleteADeepChainWhenTheHeadFails(String name, UnaryOperator<AsyncOutcome<Integer>> step) {
        AsyncOutcome.Promise<Integer> head = AsyncOutcome.promise();
        AsyncOutcome<Integer> last = chain(head.outcome(), step);

        head.fail(ERR);

        assertThat(last.join(WAIT)).isEqualTo(Outcome.failure(ERR));
    }

    private static AsyncOutcome<Integer> chain(AsyncOutcome<Integer> head, UnaryOperator<AsyncOutcome<Integer>> step) {
        AsyncOutcome<Integer> last = head;
        for (int i = 0; i < DEPTH; i++) {
            last = step.apply(last);
        }
        assertThat(last.isDone()).isFalse();
        return last;
    }

    /** One connection: every send waits for the previous one. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldCompleteAQueueOfSendsBehindAPendingOne(boolean succeeds) {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            AsyncOutcome.Promise<Integer> head = AsyncOutcome.promise();
            AsyncOutcome<Integer> tail = head.outcome();
            for (int i = 1; i <= DEPTH; i++) {
                int n = i;
                tail = AsyncOutcome.zip(tail, AsyncOutcome.supply(() -> n, pool)).map(t -> t._2);
            }

            pool.execute(() -> {
                if (succeeds) head.succeed(0); else head.fail(ERR);
            });

            assertThat(tail.join(WAIT)).isEqualTo(succeeds ? Outcome.success(DEPTH) : Outcome.failure(ERR));
        } finally {
            pool.shutdownNow();
        }
    }
}
