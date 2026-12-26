package ca.venn.velocity.config;

import jakarta.validation.constraints.NotBlank;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Where loads are read from and responses are written to.
 *
 * @param output a file; if it is missing or empty, responses go to standard output
 */
@Validated
@ConfigurationProperties("app")
public record InputOutputFileProperties(
        @NotBlank(message = "is required, for example --app.input=input.txt") String input,
        @Nullable String output) {

    public boolean writesToStandardOutput() {
        return output == null || output.isBlank();
    }
}
