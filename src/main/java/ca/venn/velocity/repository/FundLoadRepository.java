package ca.venn.velocity.repository;

import ca.venn.velocity.model.LimitCheckResult;
import ca.venn.velocity.model.database.Usage;
import ca.venn.velocity.model.request.ValidatedFundLoadAttempt;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;

/** A customerRowId is the numeric key of a customer row, not the customer ID from the input. */
@Repository
public class FundLoadRepository {
    private final JdbcTemplate jdbcTemplate;

    public FundLoadRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Serializes decisions for one customer until the surrounding transaction ends, and
     * returns the customerRowId. Other customers are not blocked. The row is created on the
     * customer's first load, because there must be something to lock before any load is stored.
     */
    public long lockCustomer(String customerId) {
        // Select first: an insert uses up a sequence value even if the customer exists.
        return selectForUpdate(customerId).orElseGet(() -> {
            jdbcTemplate.update("INSERT INTO customer (customer_id) VALUES (?) ON CONFLICT DO NOTHING", customerId);
            return selectForUpdate(customerId).orElseThrow();
        });
    }

    public boolean exists(long customerRowId, String loadId) {
        Long matchingLoads = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM load_attempt WHERE customer_row_id = ? AND load_id = ?
                """, Long.class, customerRowId, loadId);
        return matchingLoads != null && matchingLoads > 0;
    }

    /** Sums accepted loads only. The load's day always falls within its week. */
    public Usage findUsage(long customerRowId, ValidatedFundLoadAttempt load) {
        OffsetDateTime dayStart = startOf(load.loadDay());
        OffsetDateTime nextDayStart = startOf(load.loadDay().plusDays(1));
        OffsetDateTime weekStart = startOf(load.weekStart());
        OffsetDateTime nextWeekStart = startOf(load.weekStart().plusWeeks(1));
        return jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(CASE WHEN attempted_at >= ? AND attempted_at < ?
                                         THEN amount ELSE 0 END), 0) AS daily_amount,
                       COALESCE(SUM(CASE WHEN attempted_at >= ? AND attempted_at < ?
                                         THEN 1 ELSE 0 END), 0) AS daily_count,
                       COALESCE(SUM(amount), 0) AS weekly_amount
                FROM load_attempt
                WHERE customer_row_id = ? AND attempted_at >= ? AND attempted_at < ? AND accepted = TRUE
                """, (resultSet, rowNumber) -> new Usage(
                        resultSet.getBigDecimal("daily_amount"),
                        resultSet.getLong("daily_count"),
                        resultSet.getBigDecimal("weekly_amount")),
                dayStart, nextDayStart, dayStart, nextDayStart, customerRowId, weekStart, nextWeekStart);
    }

    public void save(long customerRowId, ValidatedFundLoadAttempt load, LimitCheckResult decision) {
        jdbcTemplate.update("""
                INSERT INTO load_attempt (customer_row_id, load_id, amount, currency, attempted_at,
                                          accepted, decline_reason)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, customerRowId, load.key().loadId(), load.amount(), load.currency().getCurrencyCode(),
                load.attemptedAt().atOffset(ZoneOffset.UTC),
                decision.accepted(), Objects.toString(decision.declineReason(), null));
    }

    private Optional<Long> selectForUpdate(String customerId) {
        return jdbcTemplate.queryForList("SELECT id FROM customer WHERE customer_id = ? FOR UPDATE",
                Long.class, customerId).stream().findFirst();
    }

    private static OffsetDateTime startOf(LocalDate day) {
        return day.atStartOfDay().atOffset(ZoneOffset.UTC);
    }
}
