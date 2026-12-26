package ca.venn.velocity.model.request;

/** Identifies a load attempt. A load ID is unique only within its customer. */
public record FundLoadAttemptKey(String customerId, String loadId) {
}
