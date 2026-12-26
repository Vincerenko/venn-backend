package ca.venn.velocity.io;

import ca.venn.velocity.model.request.FundLoadRequest;
import ca.venn.velocity.model.response.FundLoadResponse;
import ca.venn.velocity.service.FundLoadProcessingService;
import ca.venn.velocity.service.exceptions.InvalidFundLoadException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Writer;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

@Component
public class JsonLinesProcessor {
    private static final Logger log = LoggerFactory.getLogger(JsonLinesProcessor.class);
    // Windows editors may add this to the start of a UTF-8 file.
    private static final String BYTE_ORDER_MARK = "\uFEFF";

    private final JsonMapper jsonMapper;
    private final FundLoadProcessingService fundLoadProcessingService;

    public JsonLinesProcessor(JsonMapper jsonMapper, FundLoadProcessingService fundLoadProcessingService) {
        this.jsonMapper = jsonMapper;
        this.fundLoadProcessingService = fundLoadProcessingService;
    }

    /**
     * Writes one response per decided load. Malformed lines are logged and skipped;
     * any other failure, such as a lost database connection, stops processing.
     */
    public ProcessingSummary processInputLines(BufferedReader loadReader, Writer responseWriter) throws IOException {
        Map<InputLineOutcome, Long> outcomeCounts = new EnumMap<>(InputLineOutcome.class);
        long lineNumber = 0;
        String line;
        while ((line = loadReader.readLine()) != null) {
            lineNumber++;
            String lineContent = lineNumber == 1 ? withoutByteOrderMark(line) : line;
            outcomeCounts.merge(processLine(lineContent, lineNumber, responseWriter), 1L, Long::sum);
        }
        ProcessingSummary summary = ProcessingSummary.of(outcomeCounts);
        log.info("Processing complete: accepted={}, declined={}, duplicates={}, invalid={}",
                summary.accepted(), summary.declined(), summary.duplicates(), summary.invalid());
        return summary;
    }

    private InputLineOutcome processLine(String line, long lineNumber, Writer responseWriter) throws IOException {
        try {
            if (line.isBlank()) {
                return InputLineOutcome.BLANK;
            }
            Optional<FundLoadResponse> response = fundLoadProcessingService.processFundLoad(parseLoadRequest(line));
            if (response.isEmpty()) {
                return InputLineOutcome.DUPLICATE;
            }
            writeResponse(response.get(), lineNumber, responseWriter);
            return response.get().accepted() ? InputLineOutcome.ACCEPTED : InputLineOutcome.DECLINED;
        } catch (InvalidFundLoadException e) {
            log.warn("Skipping line {}: {}", lineNumber, e.getMessage());
            return InputLineOutcome.INVALID;
        } catch (RuntimeException e) {
            throw new IllegalStateException("Failed to process input line " + lineNumber, e);
        }
    }

    private FundLoadRequest parseLoadRequest(String line) {
        try {
            return jsonMapper.readValue(line, FundLoadRequest.class);
        } catch (JacksonException e) {
            // The parser's message can quote the input, which may hold sensitive data.
            Object errorColumn = e.getLocation() == null ? "unknown" : e.getLocation().getColumnNr();
            throw new InvalidFundLoadException("not a valid load JSON, see column " + errorColumn, e);
        }
    }

    private void writeResponse(FundLoadResponse response, long lineNumber, Writer responseWriter)
            throws IOException {
        String json = jsonMapper.writeValueAsString(response);
        try {
            responseWriter.write(json);
            responseWriter.write('\n');
            responseWriter.flush();
        } catch (IOException e) {
            throw new IOException("Failed to write the response for input line " + lineNumber, e);
        }
    }

    private static String withoutByteOrderMark(String line) {
        return line.startsWith(BYTE_ORDER_MARK) ? line.substring(1) : line;
    }
}
