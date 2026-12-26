package ca.venn.velocity.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Profile;

/**
 * Where loads are read from and responses are written to.
 *
 * @param output       a file, or "-" for standard output
 * @param outputAppend whether to keep what the output file already contains
 */
@ConfigurationProperties("app")
@Profile("!api")
public record FileProperties(String input, String output, boolean outputAppend) {
    private static final String STANDARD_OUTPUT = "-";

    public FileProperties {
        if (input == null || input.isBlank()) {
            throw new IllegalArgumentException("app.input is required, for example --app.input=input.txt");
        }
        if (output == null || output.isBlank()) {
            throw new IllegalArgumentException("app.output must be a file, or - for standard output");
        }
    }

    public boolean writesToStandardOutput() {
        return STANDARD_OUTPUT.equals(output);
    }
}
