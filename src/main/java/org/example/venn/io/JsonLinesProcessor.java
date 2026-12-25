package org.example.venn.io;

import org.example.venn.model.LoadRequest;
import org.example.venn.model.LoadResponse;
import org.example.venn.service.LoadProcessingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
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

    public void process(BufferedReader reader, Writer writer) throws IOException {
        long lineNumber = 0;
        long accepted = 0;
        long declined = 0;
        long duplicates = 0;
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
        log.info("Processing complete: accepted={}, declined={}, duplicates={}",
                accepted, declined, duplicates);
    }
}
