package ca.venn.velocity.io;

import ca.venn.velocity.VennApplication;
import ca.venn.velocity.config.InputOutputFileProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Starts the real application the way a user does, with real files. */
@ExtendWith(OutputCaptureExtension.class)
class FileRunnerTest {
    private static final String FIRST = load("1", "$100.00");
    private static final String SECOND = load("2", "$5000.00");
    private static final String FIRST_RESPONSE = "{\"id\":\"1\",\"customer_id\":\"100\",\"accepted\":true}";
    private static final String SECOND_RESPONSE = "{\"id\":\"2\",\"customer_id\":\"100\",\"accepted\":false}";

    @TempDir
    Path directory;
    private Path inputFile;
    private Path outputFile;

    @BeforeEach
    void setUp() {
        inputFile = directory.resolve("input.txt");
        outputFile = directory.resolve("output.txt");
    }

    @Test
    void repeatedRunsOfTheProvidedFileGiveTheSameCompleteOutput() throws IOException {
        List<String> expected = Files.readAllLines(
                Path.of("src/test/resources/test-data/provided/output.txt"));

        for (int run = 1; run <= 2; run++) {
            run("--app.input=src/test/resources/test-data/provided/input.txt", "--app.output=" + outputFile);
            assertThat(outputFile).as("run %d", run).content().hasLineCount(999);
            assertThat(Files.readAllLines(outputFile)).as("run %d", run).isEqualTo(expected);
        }
    }

    @Test
    void writesOnlyResponsesToStandardOutput(CapturedOutput console) throws IOException {
        Files.write(inputFile, List.of(FIRST, "{bad", SECOND));

        run("--app.input=" + inputFile);

        assertThat(console.getOut().lines()).containsExactly(FIRST_RESPONSE, SECOND_RESPONSE);
        assertThat(console.getErr())
                .contains("Skipping line 2")
                .contains("customer_id=100, id=2, reason=DAILY_AMOUNT_EXCEEDED")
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
        byte[] broken = load("9", "$1.00").getBytes(StandardCharsets.UTF_8);
        broken[broken.length / 2] = (byte) 0xFF;
        // An invalid byte inside an otherwise valid ID must not be replaced silently.
        byte[] brokenId = load("9", "$1.00").replace("\"9\"", "\"\u00FF\"")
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
        assertThat(console.getErr()).contains("Skipping line 2: ",
                "Skipping line 3: id must contain 1 to 64 digits");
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
                .hasStackTraceContaining("is required, for example --app.input=input.txt");
        assertExplainedWithoutAStackTrace(console, "is required, for example --app.input=input.txt");
        assertThat(outputFile).doesNotExist();
    }

    @Test
    void anEmptyOutputPropertyMeansStandardOutput(CapturedOutput console) throws IOException {
        Files.write(inputFile, List.of(FIRST));

        run("--app.input=" + inputFile, "--app.output=");

        assertThat(console.getOut().lines()).containsExactly(FIRST_RESPONSE);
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
    void missingOutputFolderIsReportedWithoutAStackTrace(CapturedOutput console) throws IOException {
        Files.write(inputFile, List.of(FIRST));
        Path missingFolder = directory.resolve("missing");

        assertThatThrownBy(() -> run("--app.input=" + inputFile,
                "--app.output=" + missingFolder.resolve("output.txt")))
                .hasMessageContaining("Output folder not found");
        assertExplainedWithoutAStackTrace(console, "Output folder not found: " + missingFolder);
        assertThat(missingFolder).doesNotExist();
    }

    @Test
    void aFailedRunKeepsThePreviousOutput() throws IOException {
        Files.write(inputFile, List.of(FIRST));
        Files.writeString(outputFile, "keep me");
        JsonLinesProcessor failing = mock();
        when(failing.processInputLines(any(), any())).thenAnswer(call -> {
            call.<Writer>getArgument(1).write("half an answer");
            throw new IllegalStateException("database is down");
        });
        FileRunner fileRunner = new FileRunner(failing,
                new InputOutputFileProperties(inputFile.toString(), outputFile.toString()));

        assertThatThrownBy(() -> fileRunner.run(new DefaultApplicationArguments()))
                .hasMessage("database is down");
        assertThat(outputFile).hasContent("keep me");
        hasNoTemporaryFile(directory);
    }

    @Test
    void aFileWithOnlyInvalidLinesFailsAndKeepsThePreviousOutput(CapturedOutput console) throws IOException {
        Files.write(inputFile, List.of("id,customer_id,load_amount", "1,2,$3.00"));
        Files.writeString(outputFile, "keep me");

        assertThatThrownBy(() -> run("--app.input=" + inputFile, "--app.output=" + outputFile))
                .hasMessageContaining("No valid load");
        assertExplainedWithoutAStackTrace(console, "No valid load in the input file, only invalid lines: 2");
        assertThat(outputFile).hasContent("keep me");
        hasNoTemporaryFile(directory);
    }

    @Test
    void anEmptyInputGivesAnEmptyOutput() throws IOException {
        Files.writeString(inputFile, "");

        run("--app.input=" + inputFile, "--app.output=" + outputFile);

        assertThat(outputFile).isEmptyFile();
    }

    @Test
    void anOutputThatIsAFolderIsReportedWithoutAStackTrace(CapturedOutput console) throws IOException {
        Files.write(inputFile, List.of(FIRST));

        assertThatThrownBy(() -> run("--app.input=" + inputFile, "--app.output=" + directory))
                .hasMessageContaining("Output is not a file");
        assertExplainedWithoutAStackTrace(console, "Output is not a file: " + directory);
    }

    @Test
    void anUnreadableInputIsReportedWithoutAStackTrace(CapturedOutput console) throws IOException {
        Files.write(inputFile, List.of(FIRST));
        assumeTrue(inputFile.toFile().setReadable(false) && !Files.isReadable(inputFile),
                "file permissions cannot be taken away here");

        assertThatThrownBy(() -> run("--app.input=" + inputFile, "--app.output=" + outputFile))
                .hasMessageContaining("Input file cannot be read");
        assertExplainedWithoutAStackTrace(console, "Input file cannot be read: " + inputFile);
        assertThat(outputFile).doesNotExist();
    }

    @Test
    void anInvalidLimitStopsTheApplication(CapturedOutput console) throws IOException {
        Files.write(inputFile, List.of(FIRST));

        assertThatThrownBy(() -> run("--app.input=" + inputFile, "--app.limits.daily-count=0"))
                .isInstanceOf(Exception.class);
        assertExplainedWithoutAStackTrace(console, "must be positive");
    }

    @Test
    void refusesToOverwriteItsOwnInput() throws IOException {
        Files.write(inputFile, List.of(FIRST));

        assertThatThrownBy(() -> run("--app.input=" + inputFile, "--app.output=" + inputFile))
                .hasMessageContaining("must be different files");
        assertThat(Files.readAllLines(inputFile)).containsExactly(FIRST);
    }

    private void hasNoTemporaryFile(Path folder) {
        assertThat(folder.toFile().list()).noneMatch(name -> name.endsWith(".tmp"));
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
                {"id":"%s","customer_id":"100","load_amount":"%s","time":"2026-01-05T12:00:00Z"}"""
                .formatted(id, amount);
    }
}
