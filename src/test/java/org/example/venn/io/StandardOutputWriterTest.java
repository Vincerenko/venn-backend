package org.example.venn.io;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StandardOutputWriterTest {
    @Test
    void writesUtf8ToStandardOutput() throws IOException {
        var bytes = new ByteArrayOutputStream();
        var writer = FileRunner.standardOutputWriter(new PrintStream(bytes, false, StandardCharsets.UTF_8));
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
        var writer = FileRunner.standardOutputWriter(broken);
        writer.write("response\n");

        assertThatThrownBy(writer::flush)
                .isInstanceOf(IOException.class)
                .hasMessage("Failed to write to standard output");
    }
}
