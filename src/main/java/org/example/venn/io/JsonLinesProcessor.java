package org.example.venn.io;

import org.example.venn.model.LoadRequest;
import org.example.venn.model.LoadResponse;
import org.example.venn.service.InvalidLoadException;
import org.example.venn.service.LoadProcessingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Writer;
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
        long lineNumber = 0;
        long accepted = 0;
        long declined = 0;
        long duplicates = 0;
        long invalid = 0;
        String line;
        while ((line = reader.readLine()) != null) {
            lineNumber++;
            if (lineNumber == 1 && line.startsWith(BYTE_ORDER_MARK)) {
                line = line.substring(1);
            }
            if (line.length() > MAX_LINE_LENGTH) {
                invalid++;
                log.warn("Skipping line {}: longer than {} characters", lineNumber, MAX_LINE_LENGTH);
                continue;
            }
            if (line.isBlank()) {
                continue;
            }
            if (hasUnpairedSurrogate(line)) {
                invalid++;
                log.warn("Skipping line {}: not valid UTF-8", lineNumber);
                continue;
            }
            Optional<LoadResponse> response;
            try {
                LoadRequest request = json.readValue(line, LoadRequest.class);
                response = service.process(request);
            } catch (JacksonException e) {
                invalid++;
                // The parser's message can quote the input, which may hold sensitive data.
                log.warn("Skipping line {}: not a valid load JSON, see column {}", lineNumber,
                        e.getLocation() == null ? "unknown" : e.getLocation().getColumnNr());
                continue;
            } catch (InvalidLoadException e) {
                invalid++;
                log.warn("Skipping line {}: {}", lineNumber, e.getMessage());
                continue;
            } catch (RuntimeException e) {
                throw new IllegalStateException("Failed to process input line " + lineNumber, e);
            }
            if (response.isEmpty()) {
                duplicates++;
                continue;
            }
            LoadResponse result = response.get();
            writer.write(json.writeValueAsString(result));
            writer.write('\n');
            writer.flush();
            if (result.accepted()) {
                accepted++;
            } else {
                declined++;
            }
        }
        ProcessingSummary summary = new ProcessingSummary(accepted, declined, duplicates, invalid);
        log.info("Processing complete: accepted={}, declined={}, duplicates={}, invalid={}",
                accepted, declined, duplicates, invalid);
        return summary;
    }

    private static boolean hasUnpairedSurrogate(String line) {
        for (int i = 0; i < line.length(); i++) {
            char current = line.charAt(i);
            if (Character.isHighSurrogate(current)) {
                if (i + 1 >= line.length() || !Character.isLowSurrogate(line.charAt(i + 1))) {
                    return true;
                }
                i++;
            } else if (Character.isLowSurrogate(current)) {
                return true;
            }
        }
        return false;
    }
}
