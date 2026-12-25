package ca.venn.velocity.model;

/** Identifies a load attempt. A load ID is unique only within its customer. */
public record LoadKey(String customerId, String loadId) {
}
