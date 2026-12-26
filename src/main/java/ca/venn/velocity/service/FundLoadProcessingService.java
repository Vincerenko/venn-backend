package ca.venn.velocity.service;

import ca.venn.velocity.model.LimitCheckResult;
import ca.venn.velocity.model.database.Usage;
import ca.venn.velocity.model.request.FundLoadAttemptKey;
import ca.venn.velocity.model.request.FundLoadRequest;
import ca.venn.velocity.model.request.ValidatedFundLoadAttempt;
import ca.venn.velocity.model.response.FundLoadResponse;
import ca.venn.velocity.repository.FundLoadRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
public class FundLoadProcessingService {
    private static final Logger log = LoggerFactory.getLogger(FundLoadProcessingService.class);

    private final FundLoadValidator fundLoadValidator;
    private final FundLoadRepository fundLoadRepository;
    private final VelocityLimits velocityLimits;

    public FundLoadProcessingService(FundLoadValidator fundLoadValidator, FundLoadRepository fundLoadRepository,
                                     VelocityLimits velocityLimits) {
        this.fundLoadValidator = fundLoadValidator;
        this.fundLoadRepository = fundLoadRepository;
        this.velocityLimits = velocityLimits;
    }

    /** Decides on a load and records the decision. Returns empty for a duplicate load ID. */
    // The lock only works if a transaction that waited for it sees what the previous one committed.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Optional<FundLoadResponse> processFundLoad(FundLoadRequest loadRequest) {
        // The key comes first: a duplicate is ignored even if its other fields are invalid.
        FundLoadAttemptKey loadKey = fundLoadValidator.validateKey(loadRequest);
        long customerRowId = fundLoadRepository.lockCustomer(loadKey.customerId());
        if (fundLoadRepository.exists(customerRowId, loadKey.loadId())) {
            log.info("Duplicate load ignored: customer_id={}, id={}", loadKey.customerId(), loadKey.loadId());
            return Optional.empty();
        }
        ValidatedFundLoadAttempt validatedLoad = fundLoadValidator.validate(loadKey, loadRequest);
        LimitCheckResult decision = decideAndSaveFundLoad(customerRowId, validatedLoad);
        return Optional.of(new FundLoadResponse(loadKey.loadId(), loadKey.customerId(), decision.accepted()));
    }

    private LimitCheckResult decideAndSaveFundLoad(long customerRowId, ValidatedFundLoadAttempt validatedLoad) {
        Usage currentUsage = fundLoadRepository.findUsage(customerRowId, validatedLoad);
        LimitCheckResult decision = velocityLimits.checkLimits(validatedLoad.amount(), currentUsage);
        fundLoadRepository.save(customerRowId, validatedLoad, decision);
        if (!decision.accepted()) {
            logDecline(validatedLoad, currentUsage, decision);
        }
        return decision;
    }

    private static void logDecline(ValidatedFundLoadAttempt load, Usage usage, LimitCheckResult decision) {
        log.info("Load declined: customer_id={}, id={}, reason={}, amount={}, "
                        + "daily_amount={}, daily_count={}, weekly_amount={}",
                load.key().customerId(), load.key().loadId(), decision.declineReason(),
                load.amount(), usage.dailyAmount(), usage.dailyCount(), usage.weeklyAmount());
    }
}
