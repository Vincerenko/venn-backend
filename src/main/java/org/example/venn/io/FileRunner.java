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

    private final JsonLinesProcessor processor;
    private final String input;
    private final String output;
    private final boolean appendOutput;

    public FileRunner(JsonLinesProcessor processor, @Value("${app.input}") String input,
                      @Value("${app.output}") String output,
                      @Value("${app.output-append}") boolean appendOutput) {
        this.processor = processor;
        this.input = input;
        this.output = output;
        this.appendOutput = appendOutput;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        Path inputPath = existingInput();
        log.info("Processing input file {}", inputPath);
        try (BufferedReader reader = LoadInput.open(inputPath);
             BufferedWriter writer = openOutput(inputPath)) {
            processor.process(reader, writer);
        }
    }

    private Path existingInput() {
        Path path = Path.of(input);
        if (!Files.isRegularFile(path)) {
            throw new IllegalArgumentException("Input file not found: " + path.toAbsolutePath());
        }
        return path;
    }

    private BufferedWriter openOutput(Path inputPath) throws IOException {
        if (STANDARD_OUTPUT.equals(output)) {
            return ResponseOutput.standardOutput(System.out);
        }
        Path outputPath = Path.of(output);
        if (Files.exists(outputPath) && Files.isSameFile(inputPath, outputPath)) {
            throw new IllegalArgumentException("Input and output must be different files");
        }
        // When history outlives the run, so must the output: earlier loads are now
        // duplicates and would not be written again.
        return appendOutput
                ? ResponseOutput.appendToFile(outputPath) : ResponseOutput.replaceFile(outputPath);
    }
}
