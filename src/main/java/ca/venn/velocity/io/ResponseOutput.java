package ca.venn.velocity.io;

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

    static BufferedWriter replaceFile(Path outputPath) throws IOException {
        return openFile(outputPath, StandardOpenOption.TRUNCATE_EXISTING);
    }

    /** Continues an existing file on a new line, even if its last line was not finished. */
    static BufferedWriter appendToFile(Path outputPath) throws IOException {
        boolean needsNewline = endsMidLine(outputPath);
        BufferedWriter fileWriter = openFile(outputPath, StandardOpenOption.APPEND);
        if (needsNewline) {
            fileWriter.write('\n'); // only buffered here, so it cannot fail and leak the writer
        }
        return fileWriter;
    }

    /** Closing the returned writer flushes it but leaves the stream open. */
    static BufferedWriter standardOutput(PrintStream printStream) {
        return new BufferedWriter(new OutputStreamWriter(
                new CheckedPrintStream(printStream), StandardCharsets.UTF_8));
    }

    private static BufferedWriter openFile(Path outputPath, StandardOpenOption writeMode) throws IOException {
        return Files.newBufferedWriter(outputPath, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.WRITE, writeMode);
    }

    private static boolean endsMidLine(Path outputPath) throws IOException {
        if (Files.notExists(outputPath) || Files.size(outputPath) == 0) {
            return false;
        }
        try (var fileChannel = Files.newByteChannel(outputPath, StandardOpenOption.READ)) {
            fileChannel.position(fileChannel.size() - 1);
            ByteBuffer lastByte = ByteBuffer.allocate(1);
            fileChannel.read(lastByte);
            return lastByte.get(0) != '\n';
        }
    }

    /**
     * PrintStream hides IOExceptions. Checking its error flag on every flush stops
     * processing when a pipe closes or standard output otherwise fails.
     */
    private static final class CheckedPrintStream extends OutputStream {
        private final PrintStream printStream;

        private CheckedPrintStream(PrintStream printStream) {
            this.printStream = printStream;
        }

        @Override
        public void write(int singleByte) {
            printStream.write(singleByte);
        }

        @Override
        public void write(byte[] bytes, int offset, int length) {
            printStream.write(bytes, offset, length);
        }

        @Override
        public void flush() throws IOException {
            if (printStream.checkError()) {
                throw new IOException("Failed to write to standard output");
            }
        }
    }
}
