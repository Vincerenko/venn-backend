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

    private final JsonMapper json;
    private final LoadProcessingService service;

    public JsonLinesProcessor(JsonMapper json, LoadProcessingService service) {
        this.json = json;
        this.service = service;
    }

    /**
     * Writes one response per decided load. Malformed lines are logged and skipped;
     * any other failure, such as a lost database connection, stops processing.
     */
    public ProcessingSummary process(BufferedReader reader, Writer writer) throws IOException {
        Map<LineOutcome, Long> counts = new EnumMap<>(LineOutcome.class);
        long lineNumber = 0;
        String line;
        while ((line = reader.readLine()) != null) {
            lineNumber++;
            String content = lineNumber == 1 ? withoutByteOrderMark(line) : line;
            counts.merge(processLine(content, lineNumber, writer), 1L, Long::sum);
        }
        ProcessingSummary summary = ProcessingSummary.of(counts);
        log.info("Processing complete: accepted={}, declined={}, duplicates={}, invalid={}",
                summary.accepted(), summary.declined(), summary.duplicates(), summary.invalid());
        return summary;
    }

    private LineOutcome processLine(String line, long lineNumber, Writer writer) throws IOException {
        try {
            requireAllowedLength(line);
            if (line.isBlank()) {
                return LineOutcome.BLANK;
            }
            Optional<LoadResponse> response = service.process(parse(line));
            if (response.isEmpty()) {
                return LineOutcome.DUPLICATE;
            }
            write(response.get(), writer);
            return response.get().accepted() ? LineOutcome.ACCEPTED : LineOutcome.DECLINED;
        } catch (InvalidLoadException e) {
            log.warn("Skipping line {}: {}", lineNumber, e.getMessage());
            return LineOutcome.INVALID;
        } catch (RuntimeException e) {
            throw new IllegalStateException("Failed to process input line " + lineNumber, e);
        }
    }

    private LoadRequest parse(String line) {
        if (UnicodeText.hasUnpairedSurrogate(line)) {
            throw new InvalidLoadException("not valid UTF-8");
        }
        try {
            return json.readValue(line, LoadRequest.class);
        } catch (JacksonException e) {
            // The parser's message can quote the input, which may hold sensitive data.
            Object column = e.getLocation() == null ? "unknown" : e.getLocation().getColumnNr();
            throw new InvalidLoadException("not a valid load JSON, see column " + column, e);
        }
    }

    private void write(LoadResponse response, Writer writer) throws IOException {
        writer.write(json.writeValueAsString(response));
        writer.write('\n');
        writer.flush();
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
