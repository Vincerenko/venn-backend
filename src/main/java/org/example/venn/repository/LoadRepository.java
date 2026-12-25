package org.example.venn.repository;

import org.example.venn.model.Usage;
import org.example.venn.model.ValidatedLoad;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.ZoneOffset;
import java.util.Objects;

@Repository
public class LoadRepository {
    private final JdbcTemplate jdbc;

    public LoadRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // Held until the surrounding transaction commits or rolls back.
    public void lockProcessing() {
        jdbc.queryForObject("SELECT lock_id FROM processing_lock WHERE lock_id = 1 FOR UPDATE",
                Integer.class);
    }

    public boolean exists(String customerId, String loadId) {
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM load_attempt WHERE customer_id = ? AND load_id = ?
                """, Long.class, customerId, loadId);
        return count != null && count > 0;
    }

    public Usage usage(ValidatedLoad load) {
        Usage day = jdbc.queryForObject("""
                SELECT COALESCE(SUM(amount_cents), 0) AS total, COUNT(*) AS quantity
                FROM load_attempt
                WHERE customer_id = ? AND load_day = ? AND accepted = TRUE
                """, (rs, row) -> new Usage(rs.getLong("total"), rs.getLong("quantity"), 0),
                load.customerId(), load.day());
        Long week = jdbc.queryForObject("""
                SELECT COALESCE(SUM(amount_cents), 0) FROM load_attempt
                WHERE customer_id = ? AND week_start = ? AND accepted = TRUE
                """, Long.class, load.customerId(), load.weekStart());
        return new Usage(Objects.requireNonNull(day).dailyCents(), day.dailyCount(),
                Objects.requireNonNull(week));
    }

    public void save(ValidatedLoad load, boolean accepted) {
        jdbc.update("""
                INSERT INTO load_attempt
                    (customer_id, load_id, amount_cents, attempted_at, load_day, week_start, accepted)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, load.customerId(), load.id(), load.amountCents(),
                load.time().atOffset(ZoneOffset.UTC), load.day(), load.weekStart(), accepted);
    }
}
