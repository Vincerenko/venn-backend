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
            if (line.isBlank()) {
                continue;
            }
            Optional<LoadResponse> response;
            try {
                LoadRequest request = json.readValue(line, LoadRequest.class);
                response = service.process(request);
            } catch (JacksonException e) {
                invalid++;
                log.warn("Skipping line {}: not a valid load JSON: {}", lineNumber, e.getOriginalMessage());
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
}
