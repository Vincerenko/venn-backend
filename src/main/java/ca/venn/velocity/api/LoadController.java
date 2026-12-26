package ca.venn.velocity.api;

import ca.venn.velocity.model.LoadRequest;
import ca.venn.velocity.model.LoadResponse;
import ca.venn.velocity.service.LoadProcessingService;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("api")
public class LoadController {
    private final LoadProcessingService loadProcessingService;

    public LoadController(LoadProcessingService loadProcessingService) {
        this.loadProcessingService = loadProcessingService;
    }

    /**
     * Unlike the file, a repeated load gets the stored decision: a client that lost
     * the first response must be able to find out whether the load was accepted.
     */
    @PostMapping("/loads")
    public LoadResponse processLoad(@RequestBody LoadRequest loadRequest) {
        return loadProcessingService.process(loadRequest)
                .orElseGet(() -> loadProcessingService.findStoredDecision(loadRequest));
    }
}
