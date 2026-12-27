package dev.yosa.ebank.notifications;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.yosa.ebank.contract.CreditEvent;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.util.backoff.FixedBackOff;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class Notifications {
    record Notification(UUID eventId, String reference, String status, String reason, Instant occurredAt) {}
    private final JdbcTemplate db;
    private final ObjectMapper json;
    Notifications(JdbcTemplate db, ObjectMapper json) { this.db = db; this.json = json; }

    @Bean
    static DefaultErrorHandler retryStorageFailures() {
        var handler = new DefaultErrorHandler(new FixedBackOff(2000L, FixedBackOff.UNLIMITED_ATTEMPTS));
        handler.addNotRetryableExceptions(JsonProcessingException.class);
        return handler;
    }

    @KafkaListener(topics = CreditEvent.TOPIC)
    void receive(String payload) throws JsonProcessingException {
        var event = json.readValue(payload, CreditEvent.class);
        if (event.type() != CreditEvent.Type.DECIDED) return;
        try {
            db.update("""
                    INSERT INTO credit_notification(event_id, customer_id, reference, status, reason, occurred_at)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, event.eventId(), event.customerId(), event.reference(), event.status(), event.reason(),
                    event.occurredAt().atOffset(ZoneOffset.UTC));
        } catch (DuplicateKeyException alreadyReceived) {
            // The event ID is the primary key; Kafka may redeliver after a commit or a replay.
        }
    }

    @GetMapping("/api/notifications")
    List<Notification> mine(@AuthenticationPrincipal Jwt actor) {
        return db.query("SELECT * FROM credit_notification WHERE customer_id = ? ORDER BY occurred_at DESC",
                (rs, i) -> new Notification(rs.getObject("event_id", UUID.class), rs.getString("reference"),
                        rs.getString("status"), rs.getString("reason"), rs.getObject("occurred_at", OffsetDateTime.class).toInstant()),
                actor.getSubject());
    }
}
