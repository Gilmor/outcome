package cz.gil.outcome.benchmark;

import cz.gil.outcome.Outcome;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
public class CombinatorBenchmark {

    @Param({"10", "100", "1000"})
    public int size;

    private List<Outcome<String>> outcomes;
    private CompletableFuture<String>[] futures;

    @SuppressWarnings("unchecked")
    @Setup
    public void setup() {
        outcomes = new ArrayList<>(size);
        futures = new CompletableFuture[size];
        for (int i = 0; i < size; i++) {
            outcomes.add(Outcome.success("v" + i));
            futures[i] = CompletableFuture.completedFuture("v" + i);
        }
    }

    @Benchmark
    public Object outcomeSequence() {
        return Outcome.sequence(outcomes);
    }

    @Benchmark
    public Object cfAllOf() {
        CompletableFuture.allOf(futures).join();
        return Arrays.stream(futures)
                .map(CompletableFuture::join)
                .collect(Collectors.toList());
    }
}
