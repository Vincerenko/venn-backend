package ca.venn.velocity.model;

import java.math.BigDecimal;

public record Usage(BigDecimal dailyAmount, long dailyCount, BigDecimal weeklyAmount) {
}
