package org.example.venn.io;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Opens the places responses can be written to. */
final class ResponseOutput {
    private ResponseOutput() {
    }

    static BufferedWriter replaceFile(Path path) throws IOException {
        return openFile(path, StandardOpenOption.TRUNCATE_EXISTING);
    }

    /** Continues an existing file on a new line, even if its last line was not finished. */
    static BufferedWriter appendToFile(Path path) throws IOException {
        boolean needsNewline = endsMidLine(path);
        BufferedWriter writer = openFile(path, StandardOpenOption.APPEND);
        if (needsNewline) {
            writer.write('\n'); // only buffered here, so it cannot fail and leak the writer
        }
        return writer;
    }

    /** Closing the returned writer flushes it but leaves the stream open. */
    static BufferedWriter standardOutput(PrintStream stream) {
        return new BufferedWriter(new OutputStreamWriter(
                new CheckedPrintStream(stream), StandardCharsets.UTF_8));
    }

    private static BufferedWriter openFile(Path path, StandardOpenOption mode) throws IOException {
        return Files.newBufferedWriter(path, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.WRITE, mode);
    }

    private static boolean endsMidLine(Path path) throws IOException {
        if (Files.notExists(path) || Files.size(path) == 0) {
            return false;
        }
        try (var channel = Files.newByteChannel(path, StandardOpenOption.READ)) {
            channel.position(channel.size() - 1);
            ByteBuffer last = ByteBuffer.allocate(1);
            channel.read(last);
            return last.get(0) != '\n';
        }
    }

    /**
     * PrintStream hides IOExceptions. Checking its error flag on every flush stops
     * processing when a pipe closes or standard output otherwise fails.
     */
    private static final class CheckedPrintStream extends OutputStream {
        private final PrintStream stream;

        private CheckedPrintStream(PrintStream stream) {
            this.stream = stream;
        }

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
    }
}
