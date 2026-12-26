package ca.venn.velocity.io;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

/** Opens the places responses can be written to. */
final class ResponseOutput {
    private ResponseOutput() {
    }

    /** Closing the returned writer flushes it but leaves the stream open. */
    static BufferedWriter standardOutput(PrintStream printStream) {
        return new BufferedWriter(new OutputStreamWriter(
                new CheckedPrintStream(printStream), StandardCharsets.UTF_8));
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
