package cz.gil.outcome;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies TRACE-level structured logging in AsyncOutcome (Story 3.5).
 *
 * <p>AC5 (SLF4J not on classpath — graceful degradation) is satisfied by the existing project
 * configuration: module-info.java uses {@code requires static org.slf4j} (optional at runtime)
 * and pom.xml declares {@code slf4j-api} with {@code provided} scope. The SLF4J NOP logger
 * silently discards all log calls when no binding is present — no dedicated test is needed.
 */
class AsyncOutcomeTraceLoggingTest {

    private ListAppender<ILoggingEvent> listAppender;
    private Logger asyncLogger;

    @BeforeEach
    void setUpLogger() {
        // JPMS: add reads for logback modules (test-scope) to this named module
        Module thisModule = getClass().getModule();
        ModuleLayer.boot().findModule("ch.qos.logback.classic").ifPresent(thisModule::addReads);
        ModuleLayer.boot().findModule("ch.qos.logback.core").ifPresent(thisModule::addReads);

        asyncLogger = (Logger) LoggerFactory.getLogger(AsyncOutcome.class);
        asyncLogger.setLevel(Level.TRACE);
        listAppender = new ListAppender<>();
        listAppender.start();
        asyncLogger.addAppender(listAppender);
    }

    @AfterEach
    void tearDownLogger() {
        asyncLogger.detachAppender(listAppender);
        asyncLogger.setLevel(null);
    }

    private boolean hasLog(String fragment) {
        return listAppender.list.stream()
            .anyMatch(e -> e.getFormattedMessage().contains(fragment));
    }

    // --- AC1: Executor handoff logging ---

    @Test
    void shouldLogExecutorHandoffOnSupplyWithExecutor() {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            AsyncOutcome.supply(() -> "x", executor).join();
            assertThat(hasLog("operation=supply")).isTrue();
            assertThat(hasLog("stage=executor_handoff")).isTrue();
        } finally {
            executor.shutdown();
        }
    }

    @Test
    void shouldLogExecutorHandoffOnMapWithExecutor() {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            AsyncOutcome.success("hello")
                .map(s -> s.toUpperCase(), executor)
                .join();
            assertThat(hasLog("operation=map")).isTrue();
            assertThat(hasLog("stage=executor_handoff")).isTrue();
            assertThat(hasLog("executor=" + executor.getClass().getSimpleName())).isTrue();
        } finally {
            executor.shutdown();
        }
    }

    // --- AC2: Exception capture logging ---

    @Test
    void shouldLogFailureCaptureWhenSupplierThrows() {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            AsyncOutcome.supply(() -> { throw new RuntimeException("boom"); }, executor).join();
            assertThat(hasLog("stage=failure_capture")).isTrue();
            assertThat(hasLog("cause_type=RuntimeException")).isTrue();
            assertThat(hasLog("message=boom")).isTrue();
        } finally {
            executor.shutdown();
        }
    }

    @Test
    void shouldLogFailureCaptureWhenMapperThrows() {
        AsyncOutcome.success("hello")
            .map(s -> { throw new IllegalStateException("map-fail"); })
            .join();
        assertThat(hasLog("operation=map")).isTrue();
        assertThat(hasLog("stage=failure_capture")).isTrue();
        assertThat(hasLog("cause_type=IllegalStateException")).isTrue();
        assertThat(hasLog("message=map-fail")).isTrue();
    }

    // --- AC3: Recovery attempt logging ---

    @Test
    void shouldLogRecoveryAttemptWithSuccessOnRecover() {
        AsyncOutcome.<String>failure(Cause.of("err"))
            .recover(cause -> "recovered")
            .join();
        assertThat(hasLog("stage=recovery_attempt")).isTrue();
        assertThat(hasLog("recovered=true")).isTrue();
    }

    @Test
    void shouldLogRecoveryAttemptWithFailureWhenMapperThrows() {
        AsyncOutcome.<String>failure(Cause.of("err"))
            .recover(cause -> { throw new RuntimeException("mapper failed"); })
            .join();
        assertThat(hasLog("stage=recovery_attempt")).isTrue();
        assertThat(hasLog("recovered=false")).isTrue();
    }

    @Test
    void shouldLogRecoveryAttemptOnRecoverWith() {
        AsyncOutcome.<String>failure(Cause.of("err"))
            .recoverWith(cause -> AsyncOutcome.success("fixed"))
            .join();
        assertThat(hasLog("operation=recoverWith")).isTrue();
        assertThat(hasLog("stage=recovery_attempt")).isTrue();
        assertThat(hasLog("recovered=true")).isTrue();
    }

    // --- AC4: Chain completion logging ---

    @Test
    void shouldLogChainCompleteOnJoin() {
        AsyncOutcome.success("hello").join();
        assertThat(hasLog("operation=join")).isTrue();
        assertThat(hasLog("stage=chain_complete")).isTrue();
        assertThat(hasLog("outcome=success")).isTrue();
    }

    @Test
    void shouldLogChainCompleteOnJoinFailure() {
        AsyncOutcome.failure(Cause.of("err")).join();
        assertThat(hasLog("operation=join")).isTrue();
        assertThat(hasLog("stage=chain_complete")).isTrue();
        assertThat(hasLog("outcome=failure")).isTrue();
    }

    @Test
    void shouldLogChainCompleteOnJoinWithTimeout() {
        AsyncOutcome.success("hello").join(Duration.ofSeconds(5));
        assertThat(hasLog("operation=join")).isTrue();
        assertThat(hasLog("stage=chain_complete")).isTrue();
        assertThat(hasLog("outcome=success")).isTrue();
    }

    @Test
    void shouldLogChainCompleteOnJoinWithTimeoutFailure() {
        AsyncOutcome.failure(Cause.of("err")).join(Duration.ofSeconds(5));
        assertThat(hasLog("operation=join")).isTrue();
        assertThat(hasLog("stage=chain_complete")).isTrue();
        assertThat(hasLog("outcome=failure")).isTrue();
    }

    @Test
    void shouldLogChainCompleteOnFold() {
        AsyncOutcome.success("hello")
            .fold(cause -> "fail", s -> "ok")
            .join();
        assertThat(hasLog("operation=fold")).isTrue();
        assertThat(hasLog("stage=chain_complete")).isTrue();
        assertThat(hasLog("outcome=success")).isTrue();
    }

    @Test
    void shouldLogChainCompleteOnFoldWithFailure() {
        AsyncOutcome.failure(Cause.of("err"))
            .fold(cause -> "handled", s -> "ok")
            .join();
        assertThat(hasLog("operation=fold")).isTrue();
        assertThat(hasLog("stage=chain_complete")).isTrue();
        assertThat(hasLog("outcome=failure")).isTrue();
    }

    // --- AC6: Zero cost when TRACE disabled ---

    @Test
    void shouldEmitNoLogsWhenTraceLevelDisabled() {
        asyncLogger.setLevel(Level.DEBUG);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            AsyncOutcome.supply(() -> "hello", executor).join();
            assertThat(listAppender.list).isEmpty();
        } finally {
            executor.shutdown();
        }
    }

    // --- AC7: Sensitive data protection ---

    @Test
    void shouldNotLogSuccessValueInAnyTraceOutput() {
        String sensitive = "my-secret-token-xyz";
        AsyncOutcome.success(sensitive)
            .map(s -> s + "_mapped")
            .join();
        assertThat(listAppender.list).noneMatch(e ->
            e.getFormattedMessage().contains(sensitive));
    }

    @Test
    void shouldNotLogSuccessValueInRecoveryTraceOutput() {
        String sensitiveValue = "secret-recovery-value";
        AsyncOutcome.<String>failure(Cause.of("err"))
            .recover(cause -> sensitiveValue)
            .join();
        assertThat(listAppender.list).noneMatch(e ->
            e.getFormattedMessage().contains(sensitiveValue));
    }
}
