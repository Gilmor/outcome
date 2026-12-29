package cz.gil.outcome;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Stream;

import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Sources that are a subclass of {@code CompletableFuture}, as {@code HttpClient.sendAsync} returns:
 * every stage derived from one is of the same class and its {@code cancel} aborts the request.
 */
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class AsyncOutcomeForeignFutureTest {

    private static final Duration WAIT = Duration.ofSeconds(10);

    /** Cancelling it, or any stage derived from it, cancels the root. */
    private static final class Request<T> extends CompletableFuture<T> {
        private final Request<?> root;

        Request() {
            this.root = this;
        }

        private Request(Request<?> root) {
            this.root = root;
        }

        @Override public <U> CompletableFuture<U> newIncompleteFuture() {
            return new Request<>(root);
        }

        @Override public boolean cancel(boolean mayInterruptIfRunning) {
            boolean cancelled = super.cancel(mayInterruptIfRunning);
            if (root != this) root.cancel(mayInterruptIfRunning);
            return cancelled;
        }
    }

    private interface Wrapping extends Function<CompletableFuture<Outcome<String>>, AsyncOutcome<String>> {}

    private static Arguments entry(String name, Wrapping wrapping) {
        return arguments(name, wrapping);
    }

    /** Every way a foreign future gets in; the source holds an Outcome so that one type fits all. */
    static Stream<Arguments> entryPoints() {
        return Stream.of(
            entry("of", cf -> AsyncOutcome.of(cf).flatMap(o -> o)),
            entry("of with errorMapper", cf -> AsyncOutcome.of(cf, Cause::of).flatMap(o -> o)),
            entry("fromCompletableFuture", AsyncOutcome::fromCompletableFuture),
            entry("mapAsync", cf -> AsyncOutcome.success(1).mapAsync(i -> cf).flatMap(o -> o)),
            entry("recoverAsync", cf -> AsyncOutcome.<Outcome<String>>failure(Cause.of("first"))
                .recoverAsync(c -> cf).flatMap(o -> o)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("entryPoints")
    void shouldNotCancelAForeignSourceThroughACopy(String name, Wrapping wrapping) {
        Request<Outcome<String>> source = new Request<>();
        AsyncOutcome<String> ao = wrapping.apply(source);
        AsyncOutcome<String> sibling = ao.map(v -> v + "!");

        assertThat(ao.toCompletableFuture().cancel(true)).isTrue();
        assertThat(ao.toCompletionStage().toCompletableFuture().cancel(true)).isTrue();
        assertThat(sibling.toCompletableFuture().cancel(true)).isTrue();

        assertThat(source).isNotDone();
        assertThat(ao.isDone()).isFalse();
        assertThat(sibling.isDone()).isFalse();
        source.complete(Outcome.success("real"));
        assertThat(ao.join(WAIT)).isEqualTo(Outcome.success("real"));
        assertThat(sibling.join(WAIT)).isEqualTo(Outcome.success("real!"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("entryPoints")
    void shouldReturnPlainFutures(String name, Wrapping wrapping) {
        AsyncOutcome<String> ao = wrapping.apply(new Request<>());

        assertThat(ao.toCompletableFuture().getClass()).isEqualTo(CompletableFuture.class);
        assertThat(ao.toCompletionStage().getClass()).isEqualTo(CompletableFuture.class);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("entryPoints")
    void shouldNormaliseAFailedAndACancelledForeignSource(String name, Wrapping wrapping) {
        IOException io = new IOException("io");
        BiFunction<Boolean, Throwable, Throwable> captured = (early, thrown) -> {
            Request<Outcome<String>> source = new Request<>();
            AsyncOutcome<String> ao = early ? null : wrapping.apply(source);
            if (thrown == null) source.cancel(true); else source.completeExceptionally(thrown);
            Outcome<String> result = (early ? wrapping.apply(source) : ao).join(WAIT);
            return result.causeOption().get().exception().get();
        };

        for (boolean early : new boolean[] {true, false}) {
            assertThat(captured.apply(early, io)).isSameAs(io);
            assertThat(captured.apply(early, null)).isInstanceOf(CancellationException.class);
        }
    }

    @Test
    void shouldBeFailureWhenAForeignFutureBreaksItsOwnContract() {
        IllegalStateException thrown = new IllegalStateException("handle");
        CompletableFuture<String> broken = new CompletableFuture<>() {
            @Override public <U> CompletableFuture<U> handle(
                    BiFunction<? super String, Throwable, ? extends U> fn) {
                throw thrown;
            }
        };

        assertThat(AsyncOutcome.of(broken).join(WAIT)).isEqualTo(Outcome.failure(Cause.of(thrown)));
    }
}
