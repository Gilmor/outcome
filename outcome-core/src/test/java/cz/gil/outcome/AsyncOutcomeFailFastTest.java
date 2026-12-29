package cz.gil.outcome;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.Stream;

import io.vavr.Tuple;
import io.vavr.collection.List;
import io.vavr.collection.Seq;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Item A4 of 0.2.0: fail-fast, accumulating and racing combinators. */
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class AsyncOutcomeFailFastTest {

    private static final Duration WAIT = Duration.ofSeconds(10);
    private static final Cause E1 = Cause.of("e1");
    private static final Cause E2 = Cause.of("e2");

    /** A combinator applied to a list of inputs; `size` is the number of inputs it takes. */
    private interface Combinator extends Function<java.util.List<AsyncOutcome<String>>, AsyncOutcome<?>> {}

    private static Arguments of(String name, int size, Combinator combinator) {
        return arguments(name, size, combinator);
    }

    static Stream<Arguments> failFast() {
        return Stream.of(
            of("zip2", 2, i -> AsyncOutcome.zip(i.get(0), i.get(1))),
            of("zip3", 3, i -> AsyncOutcome.zip(i.get(0), i.get(1), i.get(2))),
            of("zip4", 4, i -> AsyncOutcome.zip(i.get(0), i.get(1), i.get(2), i.get(3))),
            of("zip5", 5, i -> AsyncOutcome.zip(i.get(0), i.get(1), i.get(2), i.get(3), i.get(4))),
            of("zip6", 6, i -> AsyncOutcome.zip(i.get(0), i.get(1), i.get(2), i.get(3), i.get(4), i.get(5))),
            of("zip7", 7, i -> AsyncOutcome.zip(i.get(0), i.get(1), i.get(2), i.get(3), i.get(4), i.get(5), i.get(6))),
            of("zip8", 8, i -> AsyncOutcome.zip(
                i.get(0), i.get(1), i.get(2), i.get(3), i.get(4), i.get(5), i.get(6), i.get(7))),
            of("sequence", 4, AsyncOutcome::sequence),
            of("traverse", 4, i -> AsyncOutcome.traverse(List.range(0, i.size()), i::get)));
    }

    static Stream<Arguments> accumulating() {
        return Stream.of(
            of("zipAccumulating2", 2, i -> AsyncOutcome.zipAccumulating(i.get(0), i.get(1))),
            of("zipAccumulating3", 3, i -> AsyncOutcome.zipAccumulating(i.get(0), i.get(1), i.get(2))),
            of("zipAccumulating4", 4, i -> AsyncOutcome.zipAccumulating(i.get(0), i.get(1), i.get(2), i.get(3))),
            of("zipAccumulating5", 5, i -> AsyncOutcome.zipAccumulating(
                i.get(0), i.get(1), i.get(2), i.get(3), i.get(4))),
            of("zipAccumulating6", 6, i -> AsyncOutcome.zipAccumulating(
                i.get(0), i.get(1), i.get(2), i.get(3), i.get(4), i.get(5))),
            of("zipAccumulating7", 7, i -> AsyncOutcome.zipAccumulating(
                i.get(0), i.get(1), i.get(2), i.get(3), i.get(4), i.get(5), i.get(6))),
            of("zipAccumulating8", 8, i -> AsyncOutcome.zipAccumulating(
                i.get(0), i.get(1), i.get(2), i.get(3), i.get(4), i.get(5), i.get(6), i.get(7))),
            of("sequenceAccumulating", 4, AsyncOutcome::sequenceAccumulating),
            of("traverseAccumulating", 4, i -> AsyncOutcome.traverseAccumulating(List.range(0, i.size()), i::get)));
    }

    static Stream<Arguments> races() {
        return Stream.of(
            of("firstSuccess array", 3, i -> AsyncOutcome.firstSuccess(i.get(0), i.get(1), i.get(2))),
            of("firstSuccess iterable", 3, i -> AsyncOutcome.firstSuccess(i)));
    }

    /** Sources that a test completes one by one, each behind an AsyncOutcome. */
    private static final class Inputs {
        final ArrayList<CompletableFuture<String>> sources = new ArrayList<>();
        final ArrayList<AsyncOutcome<String>> outcomes = new ArrayList<>();

        Inputs(int size) {
            for (int i = 0; i < size; i++) {
                CompletableFuture<String> source = new CompletableFuture<>();
                sources.add(source);
                outcomes.add(AsyncOutcome.of(source));
            }
        }

        void fail(int index, Cause cause) {
            sources.get(index).completeExceptionally(cause.toException());
        }
    }

    private static Cause causeOf(AsyncOutcome<?> result) {
        return result.join(WAIT).causeOption().get();
    }

    // --- zip, sequence, traverse ---

    @ParameterizedTest(name = "{0}")
    @MethodSource("failFast")
    void shouldFailWithoutWaitingForInputsThatNeverComplete(String name, int size, Combinator combinator) {
        for (int failing = 0; failing < size; failing++) {
            Inputs late = new Inputs(size);
            AsyncOutcome<?> result = combinator.apply(late.outcomes);
            assertThat(result.isDone()).isFalse();
            late.fail(failing, E1);
            assertThat(result.isDone()).isTrue();
            assertThat(causeOf(result)).isSameAs(E1);

            Inputs early = new Inputs(size);
            early.fail(failing, E2);
            assertThat(causeOf(combinator.apply(early.outcomes))).isSameAs(E2);
            assertThat(early.sources.stream().filter(s -> !s.isDone())).hasSize(size - 1);
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("failFast")
    void shouldPreferLeftmostOfAlreadyFailedInputs(String name, int size, Combinator combinator) {
        Inputs inputs = new Inputs(size);
        inputs.fail(size - 1, E2); // failed first, but is to the right
        inputs.fail(size - 2, E1);

        assertThat(causeOf(combinator.apply(inputs.outcomes))).isSameAs(E1);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("failFast")
    void shouldKeepFirstFailureInTime(String name, int size, Combinator combinator) {
        Inputs inputs = new Inputs(size);
        AsyncOutcome<?> result = combinator.apply(inputs.outcomes);

        inputs.fail(size - 1, E2);
        inputs.fail(0, E1);

        assertThat(causeOf(result)).isSameAs(E2);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource({"failFast", "accumulating"})
    void shouldCollectValuesInInputOrder(String name, int size, Combinator combinator) {
        Inputs inputs = new Inputs(size);
        AsyncOutcome<?> result = combinator.apply(inputs.outcomes);
        for (int i = size - 1; i >= 0; i--) {
            assertThat(result.isDone()).isFalse();
            inputs.sources.get(i).complete("v" + i);
        }

        Object value = result.join(WAIT).get();
        Seq<?> values = value instanceof io.vavr.Tuple tuple ? tuple.toSeq() : (Seq<?>) value;
        assertThat(values.map(Object::toString)).containsExactlyElementsOf(List.range(0, size).map(i -> "v" + i));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("failFast")
    void shouldFailWithCancellationOfAnInput(String name, int size, Combinator combinator) {
        for (int cancelled = 0; cancelled < size; cancelled++) {
            Inputs before = new Inputs(size);
            before.sources.get(cancelled).cancel(true);
            Inputs after = new Inputs(size);
            AsyncOutcome<?> attached = combinator.apply(after.outcomes);
            after.sources.get(cancelled).cancel(true);

            assertThat(causeOf(combinator.apply(before.outcomes)).exception().get())
                .isInstanceOf(CancellationException.class);
            assertThat(causeOf(attached).exception().get()).isInstanceOf(CancellationException.class);
        }
    }

    @Test
    void shouldGiveEmptySeqForEmptyInput() {
        Outcome<Seq<String>> empty = Outcome.success(List.empty());
        java.util.List<AsyncOutcome<String>> none = java.util.List.of();

        assertThat(AsyncOutcome.sequence(none).join(WAIT)).isEqualTo(empty);
        assertThat(AsyncOutcome.sequenceAccumulating(none).join(WAIT)).isEqualTo(empty);
        assertThat(AsyncOutcome.traverse(none, ao -> ao).join(WAIT)).isEqualTo(empty);
        assertThat(AsyncOutcome.traverseAccumulating(none, ao -> ao).join(WAIT)).isEqualTo(empty);
    }

    @Test
    void shouldStopStartingItemsOfTraverseWhenTheFunctionThrows() {
        ArrayList<Integer> started = new ArrayList<>();
        RuntimeException thrown = new RuntimeException("two");

        AsyncOutcome<Seq<Integer>> result = AsyncOutcome.traverse(List.of(1, 2, 3), i -> {
            started.add(i);
            if (i == 2) throw thrown;
            return AsyncOutcome.<Integer>promise().outcome(); // never completes
        });

        assertThat(causeOf(result)).isEqualTo(Cause.of(thrown));
        assertThat(started).containsExactly(1, 2);
    }

    @Test
    void shouldRejectNullInputs() {
        AsyncOutcome<String> ok = AsyncOutcome.success("x");
        ArrayList<AsyncOutcome<String>> withNull = new ArrayList<>();
        withNull.add(null);

        assertThatThrownBy(() -> AsyncOutcome.zip(ok, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> AsyncOutcome.sequence(withNull)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> AsyncOutcome.firstSuccess(withNull)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> AsyncOutcome.any(ok, null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldLeaveNothingOnAPendingInputOfAny() throws Exception {
        AsyncOutcome<String> neverCompletes = AsyncOutcome.<String>promise().outcome();
        for (int i = 0; i < 100; i++) {
            AsyncOutcome.Promise<String> request = AsyncOutcome.promise();
            AsyncOutcome<String> first = AsyncOutcome.any(request.outcome(), neverCompletes);
            request.succeed("done");
            assertThat(first.isDone()).isTrue();
        }

        var internal = AsyncOutcome.class.getDeclaredField("future");
        internal.setAccessible(true);
        assertThat(((CompletableFuture<?>) internal.get(neverCompletes)).getNumberOfDependents()).isZero();
    }

    // --- accumulating ---

    @ParameterizedTest(name = "{0}")
    @MethodSource("accumulating")
    void shouldWaitForAllAndKeepEveryCauseWithACancelledInput(String name, int size, Combinator combinator) {
        for (int cancelled = 0; cancelled < size; cancelled++) {
            Inputs before = new Inputs(size);
            settle(before, cancelled, size);
            assertEveryCause(combinator.apply(before.outcomes), cancelled, size);

            Inputs after = new Inputs(size);
            AsyncOutcome<?> attached = combinator.apply(after.outcomes);
            after.sources.get(cancelled).cancel(true);
            assertThat(attached.isDone()).isFalse();
            settle(after, cancelled, size);
            assertEveryCause(attached, cancelled, size);
        }
    }

    private static void settle(Inputs inputs, int cancelled, int size) {
        for (int i = 0; i < size; i++) {
            if (i == cancelled) {
                inputs.sources.get(i).cancel(true);
            } else {
                inputs.fail(i, Cause.of("e" + i));
            }
        }
    }

    private static void assertEveryCause(AsyncOutcome<?> result, int cancelled, int size) {
        Seq<Cause> causes = ((CompositeCause) causeOf(result)).causes();
        assertThat(causes).hasSize(size);
        for (int i = 0; i < size; i++) {
            if (i == cancelled) {
                assertThat(causes.get(i).exception().get()).isInstanceOf(CancellationException.class);
            } else {
                assertThat(causes.get(i).message()).isEqualTo("e" + i);
            }
        }
    }

    /** The same order in both APIs, whether the function throws, returns null or returns a failure. */
    @Test
    void shouldKeepCausesOfTraverseAccumulatingInInputOrder() {
        Seq<String> sync = messages(Outcome.traverseAccumulating(List.range(0, 6), i -> i % 3 == 0
            ? Outcome.failure(Cause.of("returned " + i)) : thrownOrNull(i)));
        ArrayList<Integer> started = new ArrayList<>();
        Seq<String> async = messages(AsyncOutcome.<Integer, String>traverseAccumulating(List.range(0, 6), i -> {
            started.add(i);
            return i % 3 == 0 ? AsyncOutcome.failure(Cause.of("returned " + i)) : thrownOrNull(i);
        }).join(WAIT));

        assertThat(sync).containsExactly("returned 0", "thrown 1", "mapper returned null Outcome",
            "returned 3", "thrown 4", "mapper returned null Outcome");
        assertThat(async).containsExactly("returned 0", "thrown 1", "mapper returned null AsyncOutcome",
            "returned 3", "thrown 4", "mapper returned null AsyncOutcome");
        assertThat(started).containsExactly(0, 1, 2, 3, 4, 5);
    }

    private static <R> R thrownOrNull(int i) {
        if (i % 3 == 1) throw new IllegalStateException("thrown " + i);
        return null;
    }

    private static Seq<String> messages(Outcome<?> outcome) {
        return ((CompositeCause) outcome.causeOption().get()).causes().map(Cause::message);
    }

    // --- races ---

    @Test
    void shouldKeepAllCausesOfFirstSuccessInInputOrder() {
        Inputs inputs = new Inputs(3);
        AsyncOutcome<String> result = AsyncOutcome.firstSuccess(inputs.outcomes);

        inputs.fail(2, Cause.of("c"));
        inputs.fail(0, Cause.of("a"));
        assertThat(result.isDone()).isFalse();
        inputs.fail(1, Cause.of("b"));

        assertThat(messages(result.join(WAIT))).containsExactly("a", "b", "c");
    }

    /** Inputs that settle at the same moment on several threads. */
    @Test
    void shouldNotLoseAnythingWhenInputsSettleAtOnce() throws Exception {
        int threads = 2;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (int round = 0; round < 20_000; round++) {
                int winner = round % (2 * threads); // in half of the rounds nobody wins
                java.util.List<AsyncOutcome.Promise<Integer>> promises =
                    Stream.generate(AsyncOutcome::<Integer>promise).limit(threads).toList();
                java.util.List<AsyncOutcome<Integer>> inputs =
                    promises.stream().map(AsyncOutcome.Promise::outcome).toList();
                AsyncOutcome<Integer> first = AsyncOutcome.firstSuccess(inputs);
                AsyncOutcome<Seq<Integer>> all = AsyncOutcome.sequence(inputs);
                AtomicInteger ready = new AtomicInteger(threads);
                for (int i = 0; i < threads; i++) {
                    int n = i;
                    pool.execute(() -> {
                        ready.decrementAndGet();
                        while (ready.get() > 0) Thread.onSpinWait();
                        if (n == winner) promises.get(n).succeed(n); else promises.get(n).fail(Cause.of("e" + n));
                    });
                }

                if (winner < threads) {
                    assertThat(first.join(WAIT)).isEqualTo(Outcome.success(winner));
                } else {
                    assertThat(messages(first.join(WAIT))).containsExactlyInAnyOrder("e0", "e1");
                }
                assertThat(causeOf(all).message()).matches("e[01]");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("races")
    void shouldFinishRaceWithCancelledInputs(String name, int size, Combinator combinator) {
        Inputs one = new Inputs(size);
        one.sources.get(0).cancel(true);
        AsyncOutcome<?> success = combinator.apply(one.outcomes);
        assertThat(success.isDone()).isFalse();
        one.sources.get(1).cancel(true);
        one.sources.get(2).complete("won");
        assertThat(success.join(WAIT)).isEqualTo(Outcome.success("won"));

        Inputs before = new Inputs(size);
        before.sources.forEach(s -> s.cancel(true));
        Inputs after = new Inputs(size);
        AsyncOutcome<?> attached = combinator.apply(after.outcomes);
        after.sources.forEach(s -> s.cancel(true));
        for (AsyncOutcome<?> allCancelled : java.util.List.of(combinator.apply(before.outcomes), attached)) {
            Seq<Cause> causes = ((CompositeCause) causeOf(allCancelled)).causes();
            assertThat(causes).hasSize(size).allSatisfy(
                c -> assertThat(c.exception().get()).isInstanceOf(CancellationException.class));
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("races")
    void shouldFinishRaceOnFirstSuccessWithoutWaiting(String name, int size, Combinator combinator) {
        Inputs inputs = new Inputs(size);
        AsyncOutcome<?> result = combinator.apply(inputs.outcomes);

        inputs.fail(0, E1);
        inputs.sources.get(2).complete("won");

        assertThat(result.join(WAIT)).isEqualTo(Outcome.success("won"));
        assertThat(inputs.sources.get(1)).isNotDone();
    }

    @Test
    void shouldFinishAnyWithACancelledInput() {
        Inputs before = new Inputs(2);
        before.sources.get(1).cancel(true);
        Inputs after = new Inputs(2);
        AsyncOutcome<String> attached = AsyncOutcome.any(after.outcomes.get(0), after.outcomes.get(1));
        after.sources.get(0).cancel(true);

        AsyncOutcome<String> already = AsyncOutcome.any(before.outcomes.get(0), before.outcomes.get(1));

        assertThat(causeOf(already).exception().get()).isInstanceOf(CancellationException.class);
        assertThat(causeOf(attached).exception().get()).isInstanceOf(CancellationException.class);
    }

    @Test
    void shouldRejectEmptyIterableInFirstSuccess() {
        assertThatThrownBy(() -> AsyncOutcome.firstSuccess(java.util.List.<AsyncOutcome<String>>of()))
            .isInstanceOf(IllegalArgumentException.class).hasMessage("asyncOutcomes must not be empty");
    }

    @Test
    void shouldZipValuesOfDifferentTypes() {
        assertThat(AsyncOutcome.zip(AsyncOutcome.success("a"), AsyncOutcome.<Integer>success(null)).join(WAIT))
            .isEqualTo(Outcome.success(Tuple.of("a", null)));
    }
}
