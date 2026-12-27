package dev.yosa.ebank.contract;

import java.time.Instant;
import java.util.UUID;

public record CreditEvent(UUID eventId, Type type, String reference, String customerId,
                          String channel, String status, String reason, Instant occurredAt) {
    public static final String TOPIC = "credit.events.v1";
    public enum Type { CREATED, DECIDED }
}
