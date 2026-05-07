package cz.gil.outcome.benchmark;

import io.vavr.control.Either;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

import cz.gil.outcome.Cause;
import cz.gil.outcome.Outcome;

import java.util.concurrent.TimeUnit;
import java.util.function.Function;

@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
public class OutcomeMapBenchmark {

    private Outcome<String> successOutcome;
    private Either<Cause, String> rightEither;

    @Setup
    public void setup() {
        successOutcome = Outcome.success("x");
        rightEither = Either.right("x");
    }

    @Benchmark
    public Object outcomeMapChain() {
        return successOutcome
                .map((Function<String, String>) s -> s + "1")
                .map((Function<String, String>) s -> s + "2")
                .flatMap(s -> Outcome.success(s + "3"));
    }

    @Benchmark
    public Object eitherMapChain() {
        return rightEither
                .map(s -> s + "1")
                .map(s -> s + "2")
                .flatMap(s -> Either.right(s + "3"));
    }
}
