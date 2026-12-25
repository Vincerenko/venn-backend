package org.example.venn.io;

import org.example.venn.model.LoadRequest;
import org.example.venn.model.LoadResponse;
import org.example.venn.service.InvalidLoadException;
import org.example.venn.service.LoadProcessingService;
import org.example.venn.util.UnicodeText;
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
    // A valid load is far shorter. Parsing a number with millions of digits takes minutes.
    private static final int MAX_LINE_LENGTH = 16_384;

    private final JsonMapper jsonMapper;
    private final LoadProcessingService loadProcessingService;

    public JsonLinesProcessor(JsonMapper jsonMapper, LoadProcessingService loadProcessingService) {
        this.jsonMapper = jsonMapper;
        this.loadProcessingService = loadProcessingService;
    }

    /**
     * Writes one response per decided load. Malformed lines are logged and skipped;
     * any other failure, such as a lost database connection, stops processing.
     */
    public ProcessingSummary process(BufferedReader loadReader, Writer responseWriter) throws IOException {
        Map<LineOutcome, Long> outcomeCounts = new EnumMap<>(LineOutcome.class);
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

    private LineOutcome processLine(String line, long lineNumber, Writer responseWriter) throws IOException {
        try {
            requireAllowedLength(line);
            if (line.isBlank()) {
                return LineOutcome.BLANK;
            }
            Optional<LoadResponse> response = loadProcessingService.process(parseLoadRequest(line));
            if (response.isEmpty()) {
                return LineOutcome.DUPLICATE;
            }
            writeResponse(response.get(), responseWriter);
            return response.get().accepted() ? LineOutcome.ACCEPTED : LineOutcome.DECLINED;
        } catch (InvalidLoadException e) {
            log.warn("Skipping line {}: {}", lineNumber, e.getMessage());
            return LineOutcome.INVALID;
        } catch (RuntimeException e) {
            throw new IllegalStateException("Failed to process input line " + lineNumber, e);
        }
    }

    private LoadRequest parseLoadRequest(String line) {
        if (UnicodeText.hasUnpairedSurrogate(line)) {
            throw new InvalidLoadException("not valid UTF-8");
        }
        try {
            return jsonMapper.readValue(line, LoadRequest.class);
        } catch (JacksonException e) {
            // The parser's message can quote the input, which may hold sensitive data.
            Object errorColumn = e.getLocation() == null ? "unknown" : e.getLocation().getColumnNr();
            throw new InvalidLoadException("not a valid load JSON, see column " + errorColumn, e);
        }
    }

    private void writeResponse(LoadResponse response, Writer responseWriter) throws IOException {
        responseWriter.write(jsonMapper.writeValueAsString(response));
        responseWriter.write('\n');
        responseWriter.flush();
    }

    private static void requireAllowedLength(String line) {
        if (line.length() > MAX_LINE_LENGTH) {
            throw new InvalidLoadException("longer than " + MAX_LINE_LENGTH + " characters");
        }
    }

    private static String withoutByteOrderMark(String line) {
        return line.startsWith(BYTE_ORDER_MARK) ? line.substring(1) : line;
    }
}
