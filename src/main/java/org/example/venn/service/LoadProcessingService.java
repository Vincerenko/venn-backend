package org.example.venn.service;

import org.example.venn.model.LoadRequest;
import org.example.venn.model.LoadResponse;
import org.example.venn.model.ValidatedLoad;
import org.example.venn.repository.LoadRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
public class LoadProcessingService {
    private final LoadValidator validator;
    private final LoadRepository repository;
    private final VelocityLimits limits;

    public LoadProcessingService(LoadValidator validator, LoadRepository repository,
                                 VelocityLimits limits) {
        this.validator = validator;
        this.repository = repository;
        this.limits = limits;
    }

    @Transactional
    public Optional<LoadResponse> process(LoadRequest request) {
        validator.validateIdentity(request);
        repository.lockProcessing();
        if (repository.exists(request.customerId(), request.id())) {
            return Optional.empty();
        }
        ValidatedLoad load = validator.validate(request);
        boolean accepted = limits.allows(load.amountCents(), repository.usage(load));
        repository.save(load, accepted);
        return Optional.of(new LoadResponse(load.id(), load.customerId(), accepted));
    }
}
