package ca.venn.velocity.service;

import ca.venn.velocity.io.FileRunner;
import ca.venn.velocity.io.JsonLinesProcessor;
import ca.venn.velocity.model.LoadRequest;
import ca.venn.velocity.model.LoadResponse;
import ca.venn.velocity.repository.LoadRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs the real service with the real database. */
@SpringBootTest(properties = "app.input=not-used")
class LoadProcessingTest {
    private static final String MONDAY = "2026-01-05T12:00:00Z";
    private static final Path INPUT = Path.of("src/test/resources/test-data/input");
    private static final Path EXPECTED_OUTPUT = Path.of("src/test/resources/test-data/expected-output");

    /** Replaced so that starting the context does not process a file. */
    @MockitoBean FileRunner fileRunner;
    @Autowired LoadProcessingService loadProcessingService;
    @Autowired LoadRepository loadRepository;
    @Autowired JsonLinesProcessor jsonLinesProcessor;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired TransactionTemplate transactionTemplate;

    @BeforeEach
    void clearHistory() {
        jdbcTemplate.update("DELETE FROM load_attempt");
        jdbcTemplate.update("DELETE FROM customer");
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
    void storedTimestampDoesNotRoundIntoTheNextDay() {
        assertThat(accepted("sun", "c", "$5000.00", "2026-01-11T23:59:59.999999999Z")).isTrue();
        assertThat(accepted("mon", "c", "$5000.00", "2026-01-12T00:00:00Z")).isTrue();

        Instant stored = jdbcTemplate.queryForObject("""
                SELECT attempted_at FROM load_attempt WHERE load_id = 'sun'
                """, (resultSet, rowNumber) -> resultSet.getObject(1, OffsetDateTime.class).toInstant());
        assertThat(stored).isEqualTo(Instant.parse("2026-01-11T23:59:59.999999Z"));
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

        assertThat(jdbcTemplate.queryForList("""
                SELECT load_id || ':' || decline_reason FROM load_attempt
                WHERE accepted = FALSE ORDER BY id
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
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM customer", Long.class)).isZero();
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
    void aLoadWaitsUntilItsCustomerIsUnlocked() throws Exception {
        process("earlier", "c", "$1.00", MONDAY);
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<Boolean> waiting = transactionTemplate.execute(status -> {
                loadRepository.lockCustomer("c");
                Future<Boolean> load = executor.submit(() -> accepted("1", "c", "$1.00", MONDAY));
                assertThatThrownBy(() -> load.get(500, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                return load;
            });
            assertThat(waiting.get()).isTrue();
        }
    }

    @Test
    @Timeout(30)
    void aLockedCustomerDoesNotBlockOthers() throws Exception {
        try (var executor = Executors.newSingleThreadExecutor()) {
            transactionTemplate.executeWithoutResult(status -> {
                loadRepository.lockCustomer("busy");
                Future<Boolean> other = executor.submit(() -> accepted("1", "free", "$1.00", MONDAY));
                assertThat(other).succeedsWithin(5, TimeUnit.SECONDS).isEqualTo(true);
            });
        }
    }

    /** Every file in test-data/input. FileRunnerTest covers the file provided with the task. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("inputFiles")
    void inputFileProducesTheExpectedOutput(String name) throws Exception {
        StringWriter writtenResponses = new StringWriter();
        try (BufferedReader loadReader = Files.newBufferedReader(INPUT.resolve(name))) {
            jsonLinesProcessor.process(loadReader, writtenResponses);
        }
        assertThat(writtenResponses.toString().lines())
                .containsExactlyElementsOf(Files.readAllLines(EXPECTED_OUTPUT.resolve(name)));
    }

    @Test
    void everyInputFileHasAnExpectedOutputAndTheOtherWayRound() throws IOException {
        assertThat(fileNames(EXPECTED_OUTPUT)).isEqualTo(fileNames(INPUT));
    }

    static List<String> inputFiles() throws IOException {
        return fileNames(INPUT);
    }

    private static List<String> fileNames(Path directory) throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return files.map(file -> file.getFileName().toString())
                    .filter(name -> name.endsWith(".txt")).sorted().toList();
        }
    }

    /**
     * Compares decisions with a deliberately simple in-memory model on random loads.
     * The provided file never reaches the daily count or the weekly limit; this does.
     */
    @ParameterizedTest(name = "seed {0}")
    @ValueSource(longs = {1, 2, 3})
    void randomLoadsMatchASimpleModel(long seed) {
        Random random = new Random(seed);
        long[] amounts = {1, 100, 100_000, 166_667, 250_000, 499_999, 500_000, 500_001};
        List<ModelLoad> history = new ArrayList<>();
        Instant time = Instant.parse("2024-12-20T00:00:00Z");

        for (int i = 0; i < 500; i++) {
            time = time.plusSeconds(random.nextInt(8 * 3600));
            String customer = "customer" + random.nextInt(2);
            String id = "load" + random.nextInt(700);
            long cents = amounts[random.nextInt(amounts.length)];

            Boolean expected = decideWithModel(history, customer, id, cents, time);
            Boolean actual = process(id, customer, "$%d.%02d".formatted(cents / 100, cents % 100),
                    time.toString()).map(LoadResponse::accepted).orElse(null);

            assertThat(actual).as("load %d: %s %s %d at %s", i, customer, id, cents, time)
                    .isEqualTo(expected);
        }
        assertThat(jdbcTemplate.queryForList("""
                SELECT DISTINCT decline_reason FROM load_attempt WHERE decline_reason IS NOT NULL
                """, String.class)).as("the random loads reach every limit").hasSize(3);
    }

    private record ModelLoad(String customer, String id, long cents, long day, boolean accepted) {
    }

    private static Boolean decideWithModel(List<ModelLoad> history, String customer, String id,
                                           long cents, Instant time) {
        long day = Math.floorDiv(time.getEpochSecond(), 86_400L);
        // 1970-01-01 was a Thursday, so shifting by three days makes weeks start on Monday.
        long week = Math.floorDiv(day + 3, 7L);
        long dailyCents = 0;
        long weeklyCents = 0;
        int dailyCount = 0;
        for (ModelLoad load : history) {
            if (!load.customer().equals(customer)) {
                continue;
            }
            if (load.id().equals(id)) {
                return null;
            }
            if (load.accepted() && Math.floorDiv(load.day() + 3, 7L) == week) {
                weeklyCents += load.cents();
                if (load.day() == day) {
                    dailyCents += load.cents();
                    dailyCount++;
                }
            }
        }
        boolean accepted = dailyCount + 1 <= 3 && dailyCents + cents <= 500_000
                && weeklyCents + cents <= 2_000_000;
        history.add(new ModelLoad(customer, id, cents, day, accepted));
        return accepted;
    }

    private Optional<LoadResponse> process(String id, String customer, String amount, String time) {
        return loadProcessingService.process(new LoadRequest(id, customer, amount, time, null));
    }

    private boolean accepted(String id, String customer, String amount, String time) {
        return process(id, customer, amount, time).orElseThrow().accepted();
    }

    private long attempts() {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM load_attempt", Long.class);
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
