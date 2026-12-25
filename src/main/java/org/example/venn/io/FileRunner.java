package org.example.venn.io;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@Component
@ConditionalOnProperty(name = "app.processing-enabled", havingValue = "true", matchIfMissing = true)
public class FileRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(FileRunner.class);
    private static final String STANDARD_OUTPUT = "-";

    private final JsonLinesProcessor jsonLinesProcessor;
    private final String inputFile;
    private final String outputTarget;
    private final boolean appendToOutputFile;

    public FileRunner(JsonLinesProcessor jsonLinesProcessor, @Value("${app.input}") String inputFile,
                      @Value("${app.output}") String outputTarget,
                      @Value("${app.output-append}") boolean appendToOutputFile) {
        this.jsonLinesProcessor = jsonLinesProcessor;
        this.inputFile = inputFile;
        this.outputTarget = outputTarget;
        this.appendToOutputFile = appendToOutputFile;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        Path inputPath = requireInputFile();
        log.info("Processing input file {}", inputPath);
        try (BufferedReader loadReader = LoadInput.open(inputPath);
             BufferedWriter responseWriter = openOutput(inputPath)) {
            jsonLinesProcessor.process(loadReader, responseWriter);
        }
    }

    private Path requireInputFile() {
        Path inputPath = Path.of(inputFile);
        if (!Files.isRegularFile(inputPath)) {
            throw new IllegalArgumentException("Input file not found: " + inputPath.toAbsolutePath());
        }
        return inputPath;
    }

    private BufferedWriter openOutput(Path inputPath) throws IOException {
        if (STANDARD_OUTPUT.equals(outputTarget)) {
            return ResponseOutput.standardOutput(System.out);
        }
        Path outputPath = Path.of(outputTarget);
        if (Files.exists(outputPath) && Files.isSameFile(inputPath, outputPath)) {
            throw new IllegalArgumentException("Input and output must be different files");
        }
        // When history outlives the run, so must the output: earlier loads are now
        // duplicates and would not be written again.
        return appendToOutputFile
                ? ResponseOutput.appendToFile(outputPath) : ResponseOutput.replaceFile(outputPath);
    }
}
