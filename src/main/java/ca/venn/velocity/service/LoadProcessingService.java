package ca.venn.velocity.service;

import ca.venn.velocity.model.Decision;
import ca.venn.velocity.model.LoadKey;
import ca.venn.velocity.model.LoadRequest;
import ca.venn.velocity.model.LoadResponse;
import ca.venn.velocity.model.StoredLoad;
import ca.venn.velocity.model.Usage;
import ca.venn.velocity.model.ValidatedLoad;
import ca.venn.velocity.repository.LoadRepository;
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
        // The key comes first: a duplicate is ignored even if its other fields are invalid.
        LoadKey loadKey = loadValidator.validateKey(loadRequest);
        loadRepository.lockCustomer(loadKey.customerId());
        if (loadRepository.exists(loadKey)) {
            log.info("Duplicate load ignored: customer_id={}, id={}", loadKey.customerId(), loadKey.loadId());
            return Optional.empty();
        }
        Decision decision = decide(loadValidator.validate(loadKey, loadRequest));
        return Optional.of(new LoadResponse(loadKey.loadId(), loadKey.customerId(), decision.accepted()));
    }

    /** Answers a repeated load with the decision made the first time. */
    @Transactional(readOnly = true)
    public LoadResponse findStoredDecision(LoadRequest loadRequest) {
        LoadKey loadKey = loadValidator.validateKey(loadRequest);
        ValidatedLoad repeatedLoad = loadValidator.validate(loadKey, loadRequest);
        StoredLoad storedLoad = loadRepository.find(loadKey);
        if (!storedLoad.load().equals(repeatedLoad)) {
            throw new ConflictingLoadException();
        }
        return new LoadResponse(loadKey.loadId(), loadKey.customerId(), storedLoad.accepted());
    }

    private Decision decide(ValidatedLoad validatedLoad) {
        Usage currentUsage = loadRepository.findUsage(validatedLoad);
        Decision decision = velocityLimits.decide(validatedLoad.amountCents(), currentUsage);
        loadRepository.save(validatedLoad, decision);
        if (!decision.accepted()) {
            logDecline(validatedLoad, currentUsage, decision);
        }
        return decision;
    }

    private static void logDecline(ValidatedLoad validatedLoad, Usage currentUsage, Decision decision) {
        log.info("Load declined: customer_id={}, id={}, reason={}, amount_cents={}, "
                        + "daily_cents={}, daily_count={}, weekly_cents={}",
                validatedLoad.key().customerId(), validatedLoad.key().loadId(), decision.declineReason(),
                validatedLoad.amountCents(), currentUsage.dailyCents(), currentUsage.dailyCount(),
                currentUsage.weeklyCents());
    }
}
