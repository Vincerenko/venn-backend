package ca.venn.velocity.repository;

import ca.venn.velocity.model.Decision;
import ca.venn.velocity.model.LoadKey;
import ca.venn.velocity.model.StoredLoad;
import ca.venn.velocity.model.Usage;
import ca.venn.velocity.model.ValidatedLoad;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;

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

    public boolean exists(LoadKey loadKey) {
        Long matchingLoads = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM load_attempt WHERE customer_id = ? AND load_id = ?
                """, Long.class, loadKey.customerId(), loadKey.loadId());
        return matchingLoads != null && matchingLoads > 0;
    }

    /** The load must exist. */
    public StoredLoad find(LoadKey loadKey) {
        return jdbcTemplate.queryForObject("""
                SELECT amount_cents, attempted_at, accepted
                FROM load_attempt WHERE customer_id = ? AND load_id = ?
                """, (resultSet, rowNumber) -> new StoredLoad(
                        new ValidatedLoad(loadKey, resultSet.getLong("amount_cents"),
                                resultSet.getObject("attempted_at", OffsetDateTime.class).toInstant()),
                        resultSet.getBoolean("accepted")),
                loadKey.customerId(), loadKey.loadId());
    }

    /** Sums accepted loads only. The load's day always falls within its week. */
    public Usage findUsage(ValidatedLoad load) {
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
                load.loadDay(), load.loadDay(), load.key().customerId(), load.weekStart());
    }

    public void save(ValidatedLoad load, Decision decision) {
        jdbcTemplate.update("""
                INSERT INTO load_attempt (customer_id, load_id, amount_cents, attempted_at,
                                          load_day, week_start, accepted, decline_reason)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, load.key().customerId(), load.key().loadId(), load.amountCents(),
                load.attemptedAt().atOffset(ZoneOffset.UTC),
                load.loadDay(), load.weekStart(),
                decision.accepted(), Objects.toString(decision.declineReason(), null));
    }
}
