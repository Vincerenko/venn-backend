package org.example.venn.service;

import org.example.venn.io.JsonLinesProcessor;
import org.example.venn.model.LoadRequest;
import org.example.venn.model.LoadResponse;
import org.example.venn.repository.LoadRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.BufferedReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Behaviour that must be the same on every supported database. */
@SpringBootTest(properties = "app.processing-enabled=false")
abstract class LoadProcessingContract {
    private static final String MONDAY = "2026-01-05T12:00:00Z";

    @Autowired LoadProcessingService service;
    @Autowired LoadRepository repository;
    @Autowired JsonLinesProcessor processor;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transaction;

    @BeforeEach
    void clearHistory() {
        jdbc.update("DELETE FROM load_attempt");
        jdbc.update("DELETE FROM customer");
    }

    @Test
    void dailyAmountAllowsExactlyTheLimitAndIgnoresDeclinedLoads() {
        assertThat(accepted("1", "c", "$3000.00", MONDAY)).isTrue();
        assertThat(accepted("2", "c", "$3000.00", MONDAY)).isFalse();
        assertThat(accepted("3", "c", "$2000.00", MONDAY)).isTrue();
        assertThat(accepted("4", "c", "$0.01", MONDAY)).isFalse();
    }

    @Test
    void fourthLoadOfTheDayIsDeclined() {
        assertThat(accepted("0", "c", "$6000.00", MONDAY)).isFalse();
        assertThat(accepted("1", "c", "$400.00", MONDAY)).isTrue();
        assertThat(accepted("2", "c", "$400.00", MONDAY)).isTrue();
        assertThat(accepted("3", "c", "$400.00", MONDAY)).isTrue();
        assertThat(accepted("4", "c", "$400.00", MONDAY)).isFalse();
    }

    @Test
    void dailyLimitsResetAtMidnightUtc() {
        assertThat(accepted("1", "c", "$5000.00", "2026-01-05T23:59:59Z")).isTrue();
        assertThat(accepted("2", "c", "$1.00", "2026-01-05T23:59:59.999Z")).isFalse();
        assertThat(accepted("3", "c", "$5000.00", "2026-01-06T00:00:00Z")).isTrue();
    }

    @Test
    void weeklyLimitResetsOnMonday() {
        for (int day = 5; day <= 8; day++) {
            assertThat(accepted("d" + day, "c", "$5000.00", "2026-01-0" + day + "T12:00:00Z")).isTrue();
        }
        assertThat(accepted("sun", "c", "$0.01", "2026-01-11T23:59:59Z")).isFalse();
        assertThat(accepted("mon", "c", "$5000.00", "2026-01-12T00:00:00Z")).isTrue();
    }

    @Test
    void weeklyLimitSpansTheYearBoundary() {
        for (int day = 28; day <= 31; day++) {
            assertThat(accepted("d" + day, "c", "$5000.00", "2026-12-" + day + "T12:00:00Z")).isTrue();
        }
        assertThat(accepted("jan1", "c", "$1.00", "2027-01-01T12:00:00Z")).isFalse();
        assertThat(accepted("jan4", "c", "$1.00", "2027-01-04T00:00:00Z")).isTrue();
    }

    @Test
    void customersHaveIndependentLimits() {
        assertThat(accepted("1", "a", "$5000.00", MONDAY)).isTrue();
        assertThat(accepted("2", "b", "$5000.00", MONDAY)).isTrue();
    }

    @Test
    void duplicatesAreIgnoredPerCustomerEvenAfterADecline() {
        assertThat(accepted("x", "c", "$6000.00", MONDAY)).isFalse();
        assertThat(process("x", "c", "$1.00", "2026-02-01T00:00:00Z")).isEmpty();
        assertThat(accepted("x", "other", "$1.00", MONDAY)).isTrue();
        assertThat(accepted("y", "c", "$5000.00", MONDAY)).isTrue();
        assertThat(process("y", "c", "$5000.00", MONDAY)).isEmpty();
        assertThat(attempts()).isEqualTo(3);
    }

    @Test
    void storesTheReasonForEachDecline() {
        process("daily", "a", "$5000.01", MONDAY);
        for (int i = 1; i <= 4; i++) {
            process("count" + i, "b", "$1.00", MONDAY);
        }
        for (int day = 5; day <= 9; day++) {
            process("week" + day, "c", "$5000.00", "2026-01-0" + day + "T12:00:00Z");
        }

        assertThat(jdbc.queryForList("""
                SELECT load_id || ':' || decline_reason FROM load_attempt
                WHERE accepted = FALSE ORDER BY customer_id
                """, String.class)).containsExactly(
                "daily:DAILY_AMOUNT_EXCEEDED",
                "count4:DAILY_COUNT_EXCEEDED",
                "week9:WEEKLY_AMOUNT_EXCEEDED");
    }

    @Test
    void invalidLoadLeavesNoTraceAndItsIdCanBeUsedAgain() {
        assertThatThrownBy(() -> process("1", "c", "$1.001", MONDAY))
                .isInstanceOf(InvalidLoadException.class);
        assertThat(attempts()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM customer", Long.class)).isZero();
        assertThat(accepted("1", "c", "$1.00", MONDAY)).isTrue();
    }

    @ParameterizedTest(name = "existing customer: {0}")
    @ValueSource(booleans = {true, false})
    @Timeout(30)
    void concurrentLoadsCannotExceedTheLimits(boolean existingCustomer) throws Exception {
        if (existingCustomer) {
            process("earlier", "c", "$1.00", "2026-01-01T12:00:00Z");
        }
        List<Optional<LoadResponse>> responses = inParallel(IntStream.range(0, 12)
                .<Callable<Optional<LoadResponse>>>mapToObj(
                        i -> () -> process("load" + i, "c", "$2000.00", MONDAY))
                .toList());

        assertThat(responses).allMatch(Optional::isPresent);
        assertThat(responses).filteredOn(response -> response.orElseThrow().accepted()).hasSize(2);
    }

    @Test
    @Timeout(30)
    void concurrentDuplicatesAreDecidedOnce() throws Exception {
        List<Optional<LoadResponse>> responses = inParallel(IntStream.range(0, 12)
                .<Callable<Optional<LoadResponse>>>mapToObj(
                        i -> () -> process("same", "c", "$1.00", MONDAY))
                .toList());

        assertThat(responses).filteredOn(Optional::isPresent).hasSize(1);
        assertThat(attempts()).isEqualTo(1);
    }

    @Test
    @Timeout(30)
    void aLockedCustomerDoesNotBlockOthers() throws Exception {
        try (var executor = Executors.newSingleThreadExecutor()) {
            transaction.executeWithoutResult(status -> {
                repository.lockCustomer("busy");
                Future<Boolean> other = executor.submit(() -> accepted("1", "free", "$1.00", MONDAY));
                assertThat(other).succeedsWithin(5, TimeUnit.SECONDS).isEqualTo(true);
            });
        }
    }

    @Test
    void providedFileProducesTheExpectedOutput() throws Exception {
        StringWriter output = new StringWriter();
        try (BufferedReader reader = Files.newBufferedReader(Path.of("data/input.txt"))) {
            processor.process(reader, output);
        }
        assertThat(output.toString().lines())
                .containsExactlyElementsOf(Files.readAllLines(Path.of("data/expected-output.txt")));
    }

    private Optional<LoadResponse> process(String id, String customer, String amount, String time) {
        return service.process(new LoadRequest(id, customer, amount, time));
    }

    private boolean accepted(String id, String customer, String amount, String time) {
        return process(id, customer, amount, time).orElseThrow().accepted();
    }

    private long attempts() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM load_attempt", Long.class);
    }

    /** Releases all tasks at the same moment to make them compete. */
    private static <T> List<T> inParallel(List<Callable<T>> tasks) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(tasks.size())) {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        }
    }
}
