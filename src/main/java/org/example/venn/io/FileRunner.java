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
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

@Component
@ConditionalOnProperty(name = "app.processing-enabled", havingValue = "true", matchIfMissing = true)
public class FileRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(FileRunner.class);
    private final JsonLinesProcessor processor;
    private final String input;
    private final String output;

    public FileRunner(JsonLinesProcessor processor, @Value("${app.input}") String input,
                      @Value("${app.output}") String output) {
        this.processor = processor;
        this.input = input;
        this.output = output;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        Path inputPath = Path.of(input);
        log.info("Processing input file {}", inputPath);
        try (BufferedReader reader = Files.newBufferedReader(inputPath, StandardCharsets.UTF_8)) {
            if ("-".equals(output)) {
                BufferedWriter writer = new BufferedWriter(
                        new OutputStreamWriter(System.out, StandardCharsets.UTF_8));
                processor.process(reader, writer);
                writer.flush();
            } else {
                Path outputPath = Path.of(output);
                if (Files.exists(outputPath) && Files.isSameFile(inputPath, outputPath)) {
                    throw new IllegalArgumentException("Input and output must be different files");
                }
                try (BufferedWriter writer = Files.newBufferedWriter(outputPath, StandardCharsets.UTF_8)) {
                    processor.process(reader, writer);
                }
            }
        }
    }
}
