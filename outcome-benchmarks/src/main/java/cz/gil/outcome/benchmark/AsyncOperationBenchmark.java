package cz.gil.outcome.benchmark;

import cz.gil.outcome.AsyncOutcome;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * One asynchronous call: a future that is still running when the steps are attached and is
 * completed afterwards, by the same thread, so no hand-over between threads is measured. The
 * {@code Cf} variant does the same work with plain {@link CompletableFuture}.
 *
 * <p>In {@link #failedCallCf()} the JDK wraps the error in a new
 * {@link java.util.concurrent.CompletionException} in the first dependent stage;
 * {@code AsyncOutcome} creates no exception in {@link #failedCallOutcome()}.
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class AsyncOperationBenchmark {

    private final RuntimeException error = new RuntimeException("x");
    private Integer value = 1;

    @Benchmark
    public Object mapOutcome() {
        CompletableFuture<Integer> source = new CompletableFuture<>();
        AsyncOutcome<Integer> result = AsyncOutcome.of(source).map(v -> v + 1);
        source.complete(value);
        return result.join();
    }

    @Benchmark
    public Object mapCf() {
        CompletableFuture<Integer> source = new CompletableFuture<>();
        CompletableFuture<Integer> result = source.thenApply(v -> v + 1);
        source.complete(value);
        return result.join();
    }

    @Benchmark
    public Object callOutcome() {
        CompletableFuture<Integer> source = new CompletableFuture<>();
        AsyncOutcome<Integer> result = AsyncOutcome.of(source)
                .map(v -> v + 1)
                .flatMapAsync(v -> AsyncOutcome.success(v + 1))
                .recover(cause -> 0);
        source.complete(value);
        return result.join();
    }

    @Benchmark
    public Object callCf() {
        CompletableFuture<Integer> source = new CompletableFuture<>();
        CompletableFuture<Integer> result = source
                .thenApply(v -> v + 1)
                .thenCompose(v -> CompletableFuture.completedFuture(v + 1))
                .exceptionally(t -> 0);
        source.complete(value);
        return result.join();
    }

    @Benchmark
    public Object failedCallOutcome() {
        CompletableFuture<Integer> source = new CompletableFuture<>();
        AsyncOutcome<Integer> result = AsyncOutcome.of(source)
                .map(v -> v + 1)
                .flatMapAsync(v -> AsyncOutcome.success(v + 1))
                .recover(cause -> 0);
        source.completeExceptionally(error);
        return result.join();
    }

    @Benchmark
    public Object failedCallCf() {
        CompletableFuture<Integer> source = new CompletableFuture<>();
        CompletableFuture<Integer> result = source
                .thenApply(v -> v + 1)
                .thenCompose(v -> CompletableFuture.completedFuture(v + 1))
                .exceptionally(t -> 0);
        source.completeExceptionally(error);
        return result.join();
    }
}
