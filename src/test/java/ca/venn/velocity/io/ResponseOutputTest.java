package ca.venn.velocity.io;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ResponseOutputTest {
    @Test
    void writesUtf8ToStandardOutput() throws IOException {
        var bytes = new ByteArrayOutputStream();
        var writer = ResponseOutput.standardOutput(new PrintStream(bytes, false, StandardCharsets.UTF_8));
        writer.write("load-😀\n");
        writer.flush();

        assertThat(bytes.toString(StandardCharsets.UTF_8)).isEqualTo("load-😀\n");
    }

    @Test
    void reportsFailuresThatPrintStreamWouldOtherwiseHide() throws IOException {
        var broken = new PrintStream(new OutputStream() {
            @Override
            public void write(int value) throws IOException {
                throw new IOException("output closed");
            }
        });
        var writer = ResponseOutput.standardOutput(broken);
        writer.write("response\n");

        assertThatThrownBy(writer::flush)
                .isInstanceOf(IOException.class)
                .hasMessage("Failed to write to standard output");
    }

    @Test
    void closingTheWriterFlushesItButLeavesStandardOutputOpen() throws IOException {
        var bytes = new ByteArrayOutputStream();
        var stream = new PrintStream(bytes, false, StandardCharsets.UTF_8);
        try (var writer = ResponseOutput.standardOutput(stream)) {
            writer.write("first ");
        }
        stream.print("second");
        stream.flush();

        assertThat(bytes.toString(StandardCharsets.UTF_8)).isEqualTo("first second");
        assertThat(stream.checkError()).isFalse();
    }
}
