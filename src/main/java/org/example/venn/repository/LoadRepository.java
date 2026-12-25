package org.example.venn.repository;

import org.example.venn.model.DeclineReason;
import org.example.venn.model.Usage;
import org.example.venn.model.ValidatedLoad;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

@Repository
public class LoadRepository {
    private final JdbcTemplate jdbcTemplate;

    public LoadRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Serializes decisions for one customer until the surrounding transaction ends.
     * Other customers are not blocked. The row is created on the customer's first load,
     * because there must be something to lock before any load is stored.
     */
    public void lockCustomer(String customerId) {
        jdbcTemplate.update("INSERT INTO customer (customer_id) VALUES (?) ON CONFLICT DO NOTHING", customerId);
        jdbcTemplate.queryForObject("SELECT customer_id FROM customer WHERE customer_id = ? FOR UPDATE",
                String.class, customerId);
    }

    public boolean exists(String customerId, String loadId) {
        Long matchingLoads = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM load_attempt WHERE customer_id = ? AND load_id = ?
                """, Long.class, customerId, loadId);
        return matchingLoads != null && matchingLoads > 0;
    }

    /** Sums accepted loads only. The load's day always falls within its week. */
    public Usage usage(ValidatedLoad load) {
        return jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(CASE WHEN load_day = ? THEN amount_cents ELSE 0 END), 0) AS daily_cents,
                       COALESCE(SUM(CASE WHEN load_day = ? THEN 1 ELSE 0 END), 0) AS daily_count,
                       COALESCE(SUM(amount_cents), 0) AS weekly_cents
                FROM load_attempt
                WHERE customer_id = ? AND week_start = ? AND accepted = TRUE
                """, (resultSet, rowNumber) -> new Usage(
                        resultSet.getLong("daily_cents"),
                        resultSet.getLong("daily_count"),
                        resultSet.getLong("weekly_cents")),
                load.day(), load.day(), load.customerId(), load.weekStart());
    }

    public void save(ValidatedLoad load, @Nullable DeclineReason declineReason) {
        jdbcTemplate.update("""
                INSERT INTO load_attempt (customer_id, load_id, amount_cents, attempted_at,
                                          load_day, week_start, accepted, decline_reason)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, load.customerId(), load.id(), load.amountCents(),
                load.time().truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC), load.day(), load.weekStart(),
                declineReason == null, declineReason == null ? null : declineReason.name());
    }
}
