package cz.gil.outcome.benchmark;

import cz.gil.outcome.AsyncOutcome;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Combinators over futures that are still running when they are combined. {@code allOf} is the
 * nearest plain equivalent, but it waits for all inputs also after a failure; {@code zip} and
 * {@code sequence} end with the first one.
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class AsyncCombinatorBenchmark {

    @State(Scope.Thread)
    public static class Size {
        @Param({"10", "100", "1000"})
        public int size;
    }

    @Benchmark
    public Object zipOutcome() {
        CompletableFuture<Integer> a = new CompletableFuture<>();
        CompletableFuture<Integer> b = new CompletableFuture<>();
        AsyncOutcome<?> result = AsyncOutcome.zip(AsyncOutcome.of(a), AsyncOutcome.of(b));
        a.complete(1);
        b.complete(2);
        return result.join();
    }

    @Benchmark
    public Object zipCf() {
        CompletableFuture<Integer> a = new CompletableFuture<>();
        CompletableFuture<Integer> b = new CompletableFuture<>();
        CompletableFuture<?> result = a.thenCombine(b, List::of);
        a.complete(1);
        b.complete(2);
        return result.join();
    }

    @Benchmark
    public Object sequenceOutcome(Size s) {
        CompletableFuture<Integer>[] futures = futures(s.size);
        List<AsyncOutcome<Integer>> inputs = new ArrayList<>(s.size);
        for (CompletableFuture<Integer> future : futures) {
            inputs.add(AsyncOutcome.of(future));
        }
        AsyncOutcome<?> result = AsyncOutcome.sequence(inputs);
        complete(futures);
        return result.join();
    }

    @Benchmark
    public Object sequenceCf(Size s) {
        CompletableFuture<Integer>[] futures = futures(s.size);
        CompletableFuture<List<Integer>> result = CompletableFuture.allOf(futures)
                .thenApply(ignored -> Arrays.stream(futures)
                        .map(CompletableFuture::join)
                        .collect(Collectors.toList()));
        complete(futures);
        return result.join();
    }

    @SuppressWarnings("unchecked")
    private static CompletableFuture<Integer>[] futures(int size) {
        CompletableFuture<Integer>[] futures = new CompletableFuture[size];
        for (int i = 0; i < size; i++) {
            futures[i] = new CompletableFuture<>();
        }
        return futures;
    }

    private static void complete(CompletableFuture<Integer>[] futures) {
        for (CompletableFuture<Integer> future : futures) {
            future.complete(1);
        }
    }
}
