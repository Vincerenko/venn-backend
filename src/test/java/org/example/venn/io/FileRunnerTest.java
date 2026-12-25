package org.example.venn.io;

import org.example.venn.VennApplication;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Starts the real application the way a user does, with real files. */
@ExtendWith(OutputCaptureExtension.class)
class FileRunnerTest {
    private static final String FIRST = load("1", "$100.00");
    private static final String SECOND = load("2", "$5000.00");
    private static final String FIRST_RESPONSE = "{\"id\":\"1\",\"customer_id\":\"c\",\"accepted\":true}";
    private static final String SECOND_RESPONSE = "{\"id\":\"2\",\"customer_id\":\"c\",\"accepted\":false}";

    @TempDir Path directory;
    private Path input;
    private Path output;

    @BeforeEach
    void setUp() {
        input = directory.resolve("input.txt");
        output = directory.resolve("output.txt");
    }

    @Test
    void repeatedRunsOfTheProvidedFileGiveTheSameCompleteOutput() throws IOException {
        List<String> expected = Files.readAllLines(Path.of("data/expected-output.txt"));

        for (int run = 1; run <= 2; run++) {
            run("--app.input=data/input.txt", "--app.output=" + output);
            assertThat(output).as("run %d", run).content().hasLineCount(999);
            assertThat(Files.readAllLines(output)).as("run %d", run).isEqualTo(expected);
        }
    }

    @Test
    void persistentHistoryKeepsEarlierOutputAndAddsOnlyNewResponses() throws IOException {
        String database = "--spring.datasource.url=jdbc:h2:file:" + directory.resolve("history")
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";
        String[] args = {database, "--app.output-append=true",
                "--app.input=" + input, "--app.output=" + output};

        Files.write(input, List.of(FIRST, "{bad"));
        run(args);
        Files.write(input, List.of(FIRST, SECOND));
        run(args);
        run(args);

        assertThat(Files.readAllLines(output)).containsExactly(FIRST_RESPONSE, SECOND_RESPONSE);
    }

    @Test
    void writesOnlyResponsesToStandardOutput(CapturedOutput console) throws IOException {
        Files.write(input, List.of(FIRST, "{bad", SECOND));

        run("--app.input=" + input);

        assertThat(console.getOut().lines()).containsExactly(FIRST_RESPONSE, SECOND_RESPONSE);
        assertThat(console.getErr())
                .contains("Skipping line 2")
                .contains("customer_id=c, id=2, reason=DAILY_AMOUNT_EXCEEDED")
                .contains("accepted=1, declined=1, duplicates=0, invalid=1");
    }

    @Test
    void limitsCanBeOverridden() throws IOException {
        Files.write(input, List.of(FIRST, SECOND));

        run("--app.input=" + input, "--app.output=" + output, "--app.limits.daily-amount=5100");

        assertThat(Files.readAllLines(output)).hasSize(2).allMatch(line -> line.contains("true"));
    }

    @Test
    void missingInputFailsAndLeavesOutputUntouched() throws IOException {
        Files.writeString(output, "keep me");

        assertThatThrownBy(() -> run("--app.input=" + input, "--app.output=" + output))
                .hasMessageContaining("Input file not found");
        assertThat(output).hasContent("keep me");
    }

    @Test
    void refusesToOverwriteItsOwnInput() throws IOException {
        Files.write(input, List.of(FIRST));

        assertThatThrownBy(() -> run("--app.input=" + input, "--app.output=" + input))
                .hasMessageContaining("must be different files");
        assertThat(Files.readAllLines(input)).containsExactly(FIRST);
    }

    private static void run(String... args) {
        SpringApplication.run(VennApplication.class, args).close();
    }

    private static String load(String id, String amount) {
        return """
                {"id":"%s","customer_id":"c","load_amount":"%s","time":"2026-01-05T12:00:00Z"}"""
                .formatted(id, amount);
    }
}
