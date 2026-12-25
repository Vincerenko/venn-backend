package ca.venn.velocity.io;

import ca.venn.velocity.VennApplication;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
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
    private Path inputFile;
    private Path outputFile;

    @BeforeEach
    void setUp() {
        inputFile = directory.resolve("input.txt");
        outputFile = directory.resolve("output.txt");
    }

    @Test
    void repeatedRunsOfTheProvidedFileGiveTheSameCompleteOutput() throws IOException {
        List<String> expected = Files.readAllLines(Path.of("test-data/expected-output/00-provided.txt"));

        for (int run = 1; run <= 2; run++) {
            run("--app.input=test-data/input/00-provided.txt", "--app.output=" + outputFile);
            assertThat(outputFile).as("run %d", run).content().hasLineCount(999);
            assertThat(Files.readAllLines(outputFile)).as("run %d", run).isEqualTo(expected);
        }
    }

    @Test
    void persistentHistoryKeepsEarlierOutputAndAddsOnlyNewResponses() throws IOException {
        String database = "--spring.datasource.url=jdbc:h2:file:" + directory.resolve("history")
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";
        String[] args = {database, "--app.output-append=true",
                "--app.input=" + inputFile, "--app.output=" + outputFile};

        Files.write(inputFile, List.of(FIRST, "{bad"));
        run(args);
        Files.write(inputFile, List.of(FIRST, SECOND));
        run(args);
        run(args);

        assertThat(Files.readAllLines(outputFile)).containsExactly(FIRST_RESPONSE, SECOND_RESPONSE);
    }

    @Test
    void writesOnlyResponsesToStandardOutput(CapturedOutput console) throws IOException {
        Files.write(inputFile, List.of(FIRST, "{bad", SECOND));

        run("--app.input=" + inputFile);

        assertThat(console.getOut().lines()).containsExactly(FIRST_RESPONSE, SECOND_RESPONSE);
        assertThat(console.getErr())
                .contains("Skipping line 2")
                .contains("customer_id=c, id=2, reason=DAILY_AMOUNT_EXCEEDED")
                .contains("accepted=1, declined=1, duplicates=0, invalid=1");
    }

    @Test
    void aByteOrderMarkDoesNotLoseTheFirstLoad() throws IOException {
        Files.writeString(inputFile, "\uFEFF" + FIRST + "\r\n" + SECOND);

        run("--app.input=" + inputFile, "--app.output=" + outputFile);

        assertThat(Files.readAllLines(outputFile)).containsExactly(FIRST_RESPONSE, SECOND_RESPONSE);
    }

    @Test
    void invalidUtf8AffectsOnlyItsOwnLine(CapturedOutput console) throws IOException {
        byte[] broken = load("x", "$1.00").getBytes(StandardCharsets.UTF_8);
        broken[broken.length / 2] = (byte) 0xFF;
        // An invalid byte inside an otherwise valid ID must not be replaced silently.
        byte[] brokenId = load("x", "$1.00").replace("\"x\"", "\"\u00FF\"")
                .getBytes(StandardCharsets.ISO_8859_1);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (byte[] line : List.of(FIRST.getBytes(StandardCharsets.UTF_8), broken, brokenId,
                SECOND.getBytes(StandardCharsets.UTF_8))) {
            bytes.write(line);
            bytes.write('\n');
        }
        Files.write(inputFile, bytes.toByteArray());

        run("--app.input=" + inputFile, "--app.output=" + outputFile);

        assertThat(Files.readAllLines(outputFile)).containsExactly(FIRST_RESPONSE, SECOND_RESPONSE);
        assertThat(console.getErr()).contains("Skipping line 2: not valid UTF-8",
                "Skipping line 3: not valid UTF-8");
    }

    @Test
    void preservesValidUnicodeWhileSkippingMalformedBytes() throws IOException {
        String replacement = load("a\uFFFDb", "$1.00");
        String supplementary = load("\uD83D\uDFFF", "$1.00");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.write((replacement + "\n").getBytes(StandardCharsets.UTF_8));
        bytes.write("{\"id\":\"".getBytes(StandardCharsets.UTF_8));
        bytes.write(0xFF);
        bytes.write("\",\"customer_id\":\"c\",\"load_amount\":\"$1.00\","
                .concat("\"time\":\"2026-01-05T12:00:00Z\"}\n").getBytes(StandardCharsets.UTF_8));
        bytes.write(supplementary.getBytes(StandardCharsets.UTF_8));
        Files.write(inputFile, bytes.toByteArray());

        run("--app.input=" + inputFile, "--app.output=" + outputFile);

        assertThat(Files.readAllLines(outputFile)).containsExactly(
                "{\"id\":\"a\uFFFDb\",\"customer_id\":\"c\",\"accepted\":true}",
                "{\"id\":\"\uD83D\uDFFF\",\"customer_id\":\"c\",\"accepted\":true}");
    }

    @Test
    void appendingAddsAMissingLineEndingBeforeTheNextResponse() throws IOException {
        String database = "--spring.datasource.url=jdbc:h2:file:" + directory.resolve("append-history")
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";
        String[] args = {database, "--app.output-append=true",
                "--app.input=" + inputFile, "--app.output=" + outputFile};
        Files.write(inputFile, List.of(FIRST));
        run(args);
        Files.writeString(outputFile, FIRST_RESPONSE);
        Files.write(inputFile, List.of(SECOND));

        run(args);

        assertThat(Files.readAllLines(outputFile)).containsExactly(FIRST_RESPONSE, SECOND_RESPONSE);
    }

    @Test
    void rejectedInputIsNotCopiedToTheLogs(CapturedOutput console) throws IOException {
        Files.write(inputFile, List.of("SECRET1", "{\"id\":SECRET2}", load("1", "SECRET3"),
                "{\"id\":\"1\",\"SECRET4\":1,\"SECRET4\":2}", load("SECRET5\\n", "$1.00"), FIRST));

        run("--app.input=" + inputFile, "--app.output=" + outputFile);

        assertThat(Files.readAllLines(outputFile)).containsExactly(FIRST_RESPONSE);
        assertThat(console.getErr()).contains("invalid=5").doesNotContain("SECRET");
    }

    @Test
    void limitsCanBeOverridden() throws IOException {
        Files.write(inputFile, List.of(FIRST, SECOND));

        run("--app.input=" + inputFile, "--app.output=" + outputFile, "--app.limits.daily-amount=5100");

        assertThat(Files.readAllLines(outputFile)).hasSize(2).allMatch(line -> line.contains("true"));
    }

    @Test
    void inputIsRequired(CapturedOutput console) {
        assertThatThrownBy(() -> run("--app.output=" + outputFile))
                .hasStackTraceContaining("app.input is required");
        assertExplainedWithoutAStackTrace(console, "app.input is required, for example --app.input=input.txt");
        assertThat(outputFile).doesNotExist();
    }

    @Test
    void missingInputFileFailsAndLeavesOutputUntouched(CapturedOutput console) throws IOException {
        Files.writeString(outputFile, "keep me");

        assertThatThrownBy(() -> run("--app.input=" + inputFile, "--app.output=" + outputFile))
                .hasMessageContaining("Input file not found");
        assertExplainedWithoutAStackTrace(console, "Input file not found: " + inputFile);
        assertThat(outputFile).hasContent("keep me");
    }

    @Test
    void refusesToOverwriteItsOwnInput() throws IOException {
        Files.write(inputFile, List.of(FIRST));

        assertThatThrownBy(() -> run("--app.input=" + inputFile, "--app.output=" + inputFile))
                .hasMessageContaining("must be different files");
        assertThat(Files.readAllLines(inputFile)).containsExactly(FIRST);
    }

    private static void assertExplainedWithoutAStackTrace(CapturedOutput console, String explanation) {
        assertThat(console.getErr()).contains("APPLICATION FAILED TO START", explanation)
                .doesNotContain("\tat ");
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
