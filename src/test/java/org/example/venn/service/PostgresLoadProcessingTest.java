package org.example.venn.service;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Runs the same checks on PostgreSQL. Skipped when Docker is not available. */
@Testcontainers(disabledWithoutDocker = true)
@ActiveProfiles("postgres")
class PostgresLoadProcessingTest extends LoadProcessingContract {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
}
