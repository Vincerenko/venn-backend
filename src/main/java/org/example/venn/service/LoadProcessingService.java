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
    private final LoadValidator validator;
    private final LoadRepository repository;
    private final VelocityLimits limits;

    public LoadProcessingService(LoadValidator validator, LoadRepository repository,
                                 VelocityLimits limits) {
        this.validator = validator;
        this.repository = repository;
        this.limits = limits;
    }

    /** Decides on a load and records the decision. Returns empty for a duplicate load ID. */
    @Transactional
    public Optional<LoadResponse> process(LoadRequest request) {
        validator.validateIdentity(request);
        repository.lockCustomer(request.customerId());
        if (repository.exists(request.customerId(), request.id())) {
            log.info("Duplicate load ignored: customer_id={}, id={}",
                    request.customerId(), request.id());
            return Optional.empty();
        }
        ValidatedLoad load = validator.validate(request);
        Usage usage = repository.usage(load);
        Optional<DeclineReason> declineReason = limits.check(load.amountCents(), usage);
        repository.save(load, declineReason.orElse(null));
        declineReason.ifPresent(reason -> log.info(
                "Load declined: customer_id={}, id={}, reason={}, amount_cents={}, "
                        + "daily_cents={}, daily_count={}, weekly_cents={}",
                load.customerId(), load.id(), reason, load.amountCents(),
                usage.dailyCents(), usage.dailyCount(), usage.weeklyCents()));
        return Optional.of(new LoadResponse(load.id(), load.customerId(), declineReason.isEmpty()));
    }
}
