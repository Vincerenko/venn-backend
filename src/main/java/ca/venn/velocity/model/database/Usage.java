package ca.venn.velocity.model.database;

import java.math.BigDecimal;

public record Usage(BigDecimal dailyAmount, long dailyCount, BigDecimal weeklyAmount) {
}
