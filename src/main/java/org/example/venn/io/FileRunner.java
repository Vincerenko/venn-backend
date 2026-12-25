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
import java.io.InputStreamReader;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.charset.CodingErrorAction;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

@Component
@ConditionalOnProperty(name = "app.processing-enabled", havingValue = "true", matchIfMissing = true)
public class FileRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(FileRunner.class);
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
    public void run(ApplicationArguments args) throws Exception {
        Path inputPath = Path.of(input);
        if (!Files.isRegularFile(inputPath)) {
            throw new IllegalArgumentException("Input file not found: " + inputPath.toAbsolutePath());
        }
        log.info("Processing input file {}", inputPath);
        // An unpaired surrogate cannot be produced by valid UTF-8. Use it to mark
        // decoding errors without confusing them with a literal replacement character.
        var decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE)
                .replaceWith("\uDFFF");
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                Files.newInputStream(inputPath), decoder))) {
            if ("-".equals(output)) {
                BufferedWriter writer = standardOutputWriter(System.out);
                processor.process(reader, writer);
                writer.flush();
            } else {
                Path outputPath = Path.of(output);
                if (Files.exists(outputPath) && Files.isSameFile(inputPath, outputPath)) {
                    throw new IllegalArgumentException("Input and output must be different files");
                }
                // When history outlives the run, so must the output: earlier loads are now
                // duplicates and would not be written again.
                StandardOpenOption mode = appendOutput
                        ? StandardOpenOption.APPEND : StandardOpenOption.TRUNCATE_EXISTING;
                boolean needsNewline = appendOutput && Files.exists(outputPath)
                        && Files.size(outputPath) > 0 && !endsWithNewline(outputPath);
                try (BufferedWriter writer = Files.newBufferedWriter(outputPath, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.WRITE, mode)) {
                    if (needsNewline) {
                        writer.write('\n');
                    }
                    processor.process(reader, writer);
                }
            }
        }
    }

    // PrintStream hides IOExceptions. Check its error flag on every flush so
    // processing stops when a pipe closes or standard output otherwise fails.
    static BufferedWriter standardOutputWriter(PrintStream stream) {
        OutputStream checked = new OutputStream() {
            @Override
            public void write(int value) {
                stream.write(value);
            }

            @Override
            public void write(byte[] bytes, int offset, int length) {
                stream.write(bytes, offset, length);
            }

            @Override
            public void flush() throws IOException {
                if (stream.checkError()) {
                    throw new IOException("Failed to write to standard output");
                }
            }
        };
        return new BufferedWriter(new OutputStreamWriter(checked, StandardCharsets.UTF_8));
    }

    private boolean endsWithNewline(Path path) throws IOException {
        try (var channel = Files.newByteChannel(path, StandardOpenOption.READ)) {
            channel.position(channel.size() - 1);
            ByteBuffer last = ByteBuffer.allocate(1);
            channel.read(last);
            return last.get(0) == '\n';
        }
    }
}
