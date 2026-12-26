package ca.venn.velocity.io;

import ca.venn.velocity.config.InputOutputFileProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.source.InvalidConfigurationPropertyValueException;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

@Component
public class FileRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(FileRunner.class);

    private final JsonLinesProcessor jsonLinesProcessor;
    private final InputOutputFileProperties inputOutputFileProperties;

    public FileRunner(JsonLinesProcessor jsonLinesProcessor,
                      InputOutputFileProperties inputOutputFileProperties) {
        this.jsonLinesProcessor = jsonLinesProcessor;
        this.inputOutputFileProperties = inputOutputFileProperties;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        Path inputPath = requireInputFile();
        log.info("Processing input file {}", inputPath);
        // Not Files.newBufferedReader: it stops at the first broken byte. This reader replaces
        // the byte, so only that line fails validation.
        try (BufferedReader loadReader = new BufferedReader(
                new InputStreamReader(Files.newInputStream(inputPath), StandardCharsets.UTF_8))) {
            if (inputOutputFileProperties.writesToStandardOutput()) {
                writeToStandardOutput(loadReader);
            } else {
                writeToFile(loadReader, requireOutputFile(inputPath));
            }
        }
    }

    private void writeToStandardOutput(BufferedReader loadReader) throws IOException {
        // Not closed, because that would close System.out.
        Writer responseWriter = new OutputStreamWriter(System.out, StandardCharsets.UTF_8);
        requireSomeValidLoad(jsonLinesProcessor.processInputLines(loadReader, responseWriter));
        // System.out never throws. It only remembers that a write failed.
        if (System.out.checkError()) {
            throw new IOException("Failed to write to standard output");
        }
    }

    // Written next to the output and renamed at the end, so a failed run leaves the old output as it was.
    private void writeToFile(BufferedReader loadReader, Path outputPath) throws IOException {
        Path temporaryPath = outputPath.resolveSibling(outputPath.getFileName() + "." + UUID.randomUUID() + ".tmp");
        try {
            try (BufferedWriter responseWriter =
                    Files.newBufferedWriter(temporaryPath, StandardOpenOption.CREATE_NEW)) {
                requireSomeValidLoad(jsonLinesProcessor.processInputLines(loadReader, responseWriter));
            }
            Files.move(temporaryPath, outputPath, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporaryPath);
        }
    }

    private Path requireInputFile() {
        String input = inputOutputFileProperties.input();
        Path inputPath = Path.of(input);
        require(Files.isRegularFile(inputPath), "app.input", input,
                "Input file not found: " + inputPath.toAbsolutePath());
        require(Files.isReadable(inputPath), "app.input", input,
                "Input file cannot be read: " + inputPath.toAbsolutePath());
        return inputPath;
    }

    private Path requireOutputFile(Path inputPath) throws IOException {
        String output = inputOutputFileProperties.output();
        Path outputPath = Path.of(output).toAbsolutePath();
        require(!Files.exists(outputPath) || Files.isRegularFile(outputPath), "app.output", output,
                "Output is not a file: " + outputPath);
        Path outputFolder = outputPath.getParent();
        require(Files.isDirectory(outputFolder), "app.output", output,
                "Output folder not found: " + outputFolder);
        require(Files.isWritable(outputFolder), "app.output", output,
                "Output folder is not writable: " + outputFolder);
        require(!Files.exists(outputPath) || !Files.isSameFile(inputPath, outputPath), "app.output", output,
                "Input and output must be different files");
        return outputPath;
    }

    // A file with nothing but invalid lines is almost certainly the wrong file.
    private void requireSomeValidLoad(ProcessingSummary summary) {
        long valid = summary.accepted() + summary.declined() + summary.duplicates();
        require(valid > 0 || summary.invalid() == 0, "app.input", inputOutputFileProperties.input(),
                "No valid load in the input file, only invalid lines: " + summary.invalid());
    }

    // Spring Boot reports InvalidConfigurationPropertyValueException as a short message
    // that names the property, instead of a stack trace.
    private static void require(boolean valid, String property, String value, String reason) {
        if (!valid) {
            throw new InvalidConfigurationPropertyValueException(property, value, reason);
        }
    }
}
