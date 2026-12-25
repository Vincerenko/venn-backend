package org.example.venn.service;

import org.example.venn.model.DeclineReason;
import org.example.venn.model.LoadRequest;
import org.example.venn.model.LoadResponse;
import org.example.venn.model.Usage;
import org.example.venn.model.ValidatedLoad;
import org.example.venn.repository.LoadRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
public class LoadProcessingService {
    private static final Logger log = LoggerFactory.getLogger(LoadProcessingService.class);

    private final LoadValidator loadValidator;
    private final LoadRepository loadRepository;
    private final VelocityLimits velocityLimits;

    public LoadProcessingService(LoadValidator loadValidator, LoadRepository loadRepository,
                                 VelocityLimits velocityLimits) {
        this.loadValidator = loadValidator;
        this.loadRepository = loadRepository;
        this.velocityLimits = velocityLimits;
    }

    /** Decides on a load and records the decision. Returns empty for a duplicate load ID. */
    @Transactional
    public Optional<LoadResponse> process(LoadRequest loadRequest) {
        loadValidator.validateIdentity(loadRequest);
        loadRepository.lockCustomer(loadRequest.customerId());
        if (loadRepository.exists(loadRequest.customerId(), loadRequest.id())) {
            log.info("Duplicate load ignored: customer_id={}, id={}",
                    loadRequest.customerId(), loadRequest.id());
            return Optional.empty();
        }
        ValidatedLoad validatedLoad = loadValidator.validate(loadRequest);
        Usage currentUsage = loadRepository.usage(validatedLoad);
        Optional<DeclineReason> declineReason = velocityLimits.check(validatedLoad.amountCents(), currentUsage);
        loadRepository.save(validatedLoad, declineReason.orElse(null));
        declineReason.ifPresent(reason -> log.info(
                "Load declined: customer_id={}, id={}, reason={}, amount_cents={}, "
                        + "daily_cents={}, daily_count={}, weekly_cents={}",
                validatedLoad.customerId(), validatedLoad.id(), reason, validatedLoad.amountCents(),
                currentUsage.dailyCents(), currentUsage.dailyCount(), currentUsage.weeklyCents()));
        return Optional.of(new LoadResponse(
                validatedLoad.id(), validatedLoad.customerId(), declineReason.isEmpty()));
    }
}
