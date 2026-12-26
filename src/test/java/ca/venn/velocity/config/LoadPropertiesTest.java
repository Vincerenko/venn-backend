package ca.venn.velocity.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoadPropertiesTest {
    @Test
    void currencyIsRequired() {
        assertThatThrownBy(() -> new LoadProperties(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("app.currency is required");
    }
}
