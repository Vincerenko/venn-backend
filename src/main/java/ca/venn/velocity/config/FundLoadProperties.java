package ca.venn.velocity.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Currency;

/**
 * @param currency the only accepted currency. Loads show just "$", which several currencies use.
 */
@ConfigurationProperties("app")
public record FundLoadProperties(Currency currency) {

    public FundLoadProperties {
        if (currency == null) {
            throw new IllegalArgumentException("app.currency is required, for example CAD");
        }
    }
}
