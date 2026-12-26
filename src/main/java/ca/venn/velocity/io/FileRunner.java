package ca.venn.velocity.io;

import ca.venn.velocity.config.FileProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.source.InvalidConfigurationPropertyValueException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@Component
@Profile("!api")
public class FileRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(FileRunner.class);

    private final JsonLinesProcessor jsonLinesProcessor;
    private final FileProperties fileProperties;

    public FileRunner(JsonLinesProcessor jsonLinesProcessor, FileProperties fileProperties) {
        this.jsonLinesProcessor = jsonLinesProcessor;
        this.fileProperties = fileProperties;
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

    // Spring Boot reports InvalidConfigurationPropertyValueException as a short message
    // that names the property, instead of a stack trace.
    private Path requireInputFile() {
        Path inputPath = Path.of(fileProperties.input());
        if (!Files.isRegularFile(inputPath)) {
            throw new InvalidConfigurationPropertyValueException("app.input", fileProperties.input(),
                    "Input file not found: " + inputPath.toAbsolutePath());
        }
        return inputPath;
    }

    private BufferedWriter openOutput(Path inputPath) throws IOException {
        if (fileProperties.writesToStandardOutput()) {
            return ResponseOutput.standardOutput(System.out);
        }
        Path outputPath = Path.of(fileProperties.output());
        Path outputFolder = outputPath.toAbsolutePath().getParent();
        if (outputFolder != null && !Files.isDirectory(outputFolder)) {
            throw new InvalidConfigurationPropertyValueException("app.output", fileProperties.output(),
                    "Output folder not found: " + outputFolder);
        }
        if (Files.exists(outputPath) && Files.isSameFile(inputPath, outputPath)) {
            throw new InvalidConfigurationPropertyValueException("app.output", fileProperties.output(),
                    "Input and output must be different files");
        }
        return Files.newBufferedWriter(outputPath);
    }
}
