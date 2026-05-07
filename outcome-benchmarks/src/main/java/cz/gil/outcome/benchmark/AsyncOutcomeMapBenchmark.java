package cz.gil.outcome.benchmark;

import cz.gil.outcome.AsyncOutcome;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
public class AsyncOutcomeMapBenchmark {

    private AsyncOutcome<String> completedAo;
    private CompletableFuture<String> completedCf;

    @Setup
    public void setup() {
        completedAo = AsyncOutcome.of(CompletableFuture.completedFuture("x"));
        completedCf = CompletableFuture.completedFuture("x");
    }

    @Benchmark
    public Object asyncOutcomeMapChain() {
        return completedAo
                .map(s -> s + "1")
                .map(s -> s + "2")
                .flatMapAsync(s -> AsyncOutcome.of(CompletableFuture.completedFuture(s + "3")))
                .join();
    }

    @Benchmark
    public Object cfMapChain() {
        return completedCf
                .thenApply(s -> s + "1")
                .thenApply(s -> s + "2")
                .thenCompose(s -> CompletableFuture.completedFuture(s + "3"))
                .join();
    }
}
