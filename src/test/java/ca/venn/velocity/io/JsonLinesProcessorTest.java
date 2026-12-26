package ca.venn.velocity.io;

import ca.venn.velocity.model.LoadRequest;
import ca.venn.velocity.model.LoadResponse;
import ca.venn.velocity.service.InvalidLoadException;
import ca.venn.velocity.service.LoadProcessingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class JsonLinesProcessorTest {
    private static final String VALID = """
            {"id":"1","customer_id":"c","load_amount":"$1.00","time":"2026-01-05T12:00:00Z"}""";
    private static final String RESPONSE = "{\"id\":\"1\",\"customer_id\":\"c\",\"accepted\":true}\n";

    private final LoadProcessingService loadProcessingService = mock();
    private final JsonLinesProcessor jsonLinesProcessor =
            new JsonLinesProcessor(JsonMapper.builder().build(), loadProcessingService);
    private final StringWriter writtenResponses = new StringWriter();

    @BeforeEach
    void acceptEverything() {
        when(loadProcessingService.process(any())).thenReturn(Optional.of(new LoadResponse("1", "c", true)));
    }

    @Test
    void mapsRequestAndResponseFields() throws IOException {
        process(VALID);

        verify(loadProcessingService).process(new LoadRequest("1", "c", "$1.00", "2026-01-05T12:00:00Z", null));
        assertThat(writtenResponses).hasToString(RESPONSE);
    }

    @Test
    void countsEveryOutcomeAndWritesNothingForDuplicates() throws IOException {
        when(loadProcessingService.process(any()))
                .thenReturn(Optional.of(new LoadResponse("1", "c", true)))
                .thenReturn(Optional.of(new LoadResponse("2", "c", false)))
                .thenReturn(Optional.empty());

        ProcessingSummary summary = process(VALID + "\n" + VALID + "\n" + VALID + "\n{bad");

        assertThat(summary).isEqualTo(new ProcessingSummary(1, 1, 1, 1));
        assertThat(writtenResponses.toString().lines()).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{bad", "[]", "\"text\"", "{\"id\":{}}", "{} {}", "{\"id\":\"1\""})
    void skipsMalformedJsonAndContinues(String line) throws IOException {
        ProcessingSummary summary = process(line + "\n" + VALID);

        assertThat(summary).isEqualTo(new ProcessingSummary(1, 0, 0, 1));
        assertThat(writtenResponses).hasToString(RESPONSE);
    }

    @Test
    void skipsOverlongLineWithoutParsingIt() throws IOException {
        String huge = VALID.replace("$1.00", "$" + "9".repeat(3_000_000) + ".00");

        assertThat(process(huge + "\n" + VALID)).isEqualTo(new ProcessingSummary(1, 0, 0, 1));
        verify(loadProcessingService, times(1)).process(any());
    }

    @Test
    void acceptsLineOfExactlyTheMaximumLength() throws IOException {
        String longest = VALID + " ".repeat(16_384 - VALID.length());

        assertThat(process(longest)).isEqualTo(new ProcessingSummary(1, 0, 0, 0));
        assertThat(process(longest + " ")).isEqualTo(new ProcessingSummary(0, 0, 0, 1));
    }

    @Test
    void skipsInvalidLoadAndContinues() throws IOException {
        when(loadProcessingService.process(any())).thenThrow(new InvalidLoadException("time is required"))
                .thenReturn(Optional.of(new LoadResponse("1", "c", true)));

        assertThat(process(VALID + "\n" + VALID)).isEqualTo(new ProcessingSummary(1, 0, 0, 1));
        assertThat(writtenResponses).hasToString(RESPONSE);
    }

    @Test
    void handlesEmptyInputBlankLinesAndWindowsLineEndings() throws IOException {
        assertThat(process("")).isEqualTo(new ProcessingSummary(0, 0, 0, 0));
        assertThat(process("\n  \r\n")).isEqualTo(new ProcessingSummary(0, 0, 0, 0));
        verifyNoInteractions(loadProcessingService);
        assertThat(process(VALID + "\r\n" + VALID)).isEqualTo(new ProcessingSummary(2, 0, 0, 0));
    }

    @Test
    void stopsOnInfrastructureFailureWithTheLineNumberAndKeepsEarlierOutput() {
        when(loadProcessingService.process(any())).thenReturn(Optional.of(new LoadResponse("1", "c", true)))
                .thenThrow(new DataAccessResourceFailureException("database is down"));

        assertThatThrownBy(() -> process(VALID + "\n" + VALID + "\n" + VALID))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("line 2")
                .hasCauseInstanceOf(DataAccessResourceFailureException.class);
        verify(loadProcessingService, times(2)).process(any());
        assertThat(writtenResponses).hasToString(RESPONSE);
    }

    @Test
    void stopsWhenOutputCannotBeWritten() {
        Writer broken = new Writer() {
            @Override public void write(char[] buffer, int offset, int length) throws IOException {
                throw new IOException("disk full");
            }

            @Override public void flush() {
            }

            @Override public void close() {
            }
        };

        assertThatThrownBy(() -> jsonLinesProcessor.process(
                new BufferedReader(new StringReader(VALID + "\n" + VALID)), broken))
                .isInstanceOf(IOException.class).hasMessage("disk full");
        verify(loadProcessingService, times(1)).process(any());
    }

    private ProcessingSummary process(String input) throws IOException {
        return jsonLinesProcessor.process(new BufferedReader(new StringReader(input)), writtenResponses);
    }
}
