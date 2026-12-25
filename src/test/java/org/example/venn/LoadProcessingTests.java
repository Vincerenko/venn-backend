package org.example.venn;

import org.example.venn.io.JsonLinesProcessor;
import org.example.venn.model.LoadRequest;
import org.example.venn.model.LoadResponse;
import org.example.venn.service.LoadProcessingService;
import org.example.venn.service.LoadValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "app.processing-enabled=false",
        "spring.datasource.url=jdbc:postgresql://localhost:${VENN_DB_PORT:5432}/${VENN_DB_NAME:venn}?currentSchema=venn_test",
        "spring.sql.init.schema-locations=classpath:test-schema-init.sql,classpath:schema.sql"
})
class LoadProcessingTests {
    @Autowired LoadProcessingService service;
    @Autowired LoadValidator validator;
    @Autowired JsonLinesProcessor processor;
    @Autowired JsonMapper json;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clearAttempts() {
        jdbc.update("DELETE FROM load_attempt");
    }

    private boolean accepted(String id, String customer, String amount, String time) {
        return service.process(new LoadRequest(id, customer, amount, time))
                .orElseThrow().accepted();
    }

    @Test
    void dailyAmountIncludesBoundaryAndDeclinesDoNotConsumeLimits() {
        String time = "2026-01-05T12:00:00Z";
        assertTrue(accepted("1", "c", "$3000.00", time));
        assertFalse(accepted("2", "c", "$2500.00", time));
        assertTrue(accepted("3", "c", "$2000.00", time));
        assertFalse(accepted("4", "c", "$0.01", time));
        assertTrue(accepted("1", "other", "$5000.00", time));
    }

    @Test
    void countOnlyIncludesAcceptedLoads() {
        String time = "2026-01-05T12:00:00Z";
        assertFalse(accepted("0", "c", "$6000.00", time));
        assertTrue(accepted("1", "c", "$100.00", time));
        assertTrue(accepted("2", "c", "$100.00", time));
        assertTrue(accepted("3", "c", "$100.00", time));
        assertFalse(accepted("4", "c", "$100.00", time));
        assertTrue(accepted("5", "c", "$5000.00", "2026-01-06T00:00:00Z"));
    }

    @Test
    void weeklyLimitResetsOnMonday() {
        for (int day = 5; day <= 8; day++) {
            assertTrue(accepted("d" + day, "c", "$5000.00",
                    "2026-01-0" + day + "T12:00:00Z"));
        }
        assertFalse(accepted("fri", "c", "$0.01", "2026-01-09T12:00:00Z"));
        assertFalse(accepted("sun", "c", "$1.00", "2026-01-11T23:59:59Z"));
        assertTrue(accepted("mon", "c", "$5000.00", "2026-01-12T00:00:00Z"));
    }

    @Test
    void duplicatesIncludeDeclinesAndAreScopedToCustomer() {
        String time = "2026-01-05T12:00:00Z";
        assertFalse(accepted("x", "c", "$6000.00", time));
        assertTrue(service.process(new LoadRequest("x", "c", "$100.00",
                "2026-02-01T00:00:00Z")).isEmpty());
        assertTrue(accepted("x", "other", "$100.00", time));
        assertTrue(accepted("y", "c", "$5000.00", time));
        assertTrue(service.process(new LoadRequest("y", "c", "$5000.00", time)).isEmpty());
        assertEquals(3L, jdbc.queryForObject("SELECT COUNT(*) FROM load_attempt", Long.class));
    }

    @Test
    void datesUseUtcAndMondayAcrossYearBoundary() {
        var load = validator.validate(new LoadRequest("1", "c", "$1.00",
                "2026-01-01T01:00:00+02:00"));
        assertEquals(LocalDate.of(2025, 12, 31), load.day());
        assertEquals(LocalDate.of(2025, 12, 29), load.weekStart());
    }

    @Test
    void invalidInputDoesNotChangeHistory() {
        assertThrows(IllegalArgumentException.class, () ->
                service.process(new LoadRequest("1", "c", "$0.00", "2026-01-05T00:00:00Z")));
        assertThrows(IllegalArgumentException.class, () ->
                service.process(new LoadRequest("1", "c", "$1.001", "2026-01-05T00:00:00Z")));
        assertThrows(IllegalArgumentException.class, () ->
                service.process(new LoadRequest("1", "c", "$1.00", "bad")));
        assertThrows(IllegalArgumentException.class, () ->
                service.process(new LoadRequest("", "c", "$1.00", "2026-01-05T00:00:00Z")));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM load_attempt", Long.class));
    }

    @Test
    void providedFileMatchesExpectedResponses() throws Exception {
        StringWriter output = new StringWriter();
        try (BufferedReader reader = Files.newBufferedReader(Path.of("data/input.txt"))) {
            processor.process(reader, output);
        }
        List<LoadResponse> actual = output.toString().lines()
                .map(line -> json.readValue(line, LoadResponse.class)).toList();
        List<LoadResponse> expected = Files.readAllLines(Path.of("data/expected-output.txt"))
                .stream().map(line -> json.readValue(line, LoadResponse.class)).toList();
        assertEquals(999, actual.size());
        assertEquals(expected, actual);
    }
}
