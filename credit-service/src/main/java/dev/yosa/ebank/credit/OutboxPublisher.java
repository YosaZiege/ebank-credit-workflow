package dev.yosa.ebank.credit;

import dev.yosa.ebank.contract.CreditEvent;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.admin.NewTopic;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "credit.outbox.enabled", matchIfMissing = true)
class OutboxPublisher {
    private record Event(long id, String reference, String payload) {}
    private final JdbcTemplate db;
    private final KafkaTemplate<String, String> kafka;
    OutboxPublisher(JdbcTemplate db, KafkaTemplate<String, String> kafka) { this.db = db; this.kafka = kafka; }

    @Bean
    NewTopic creditEvents() { return new NewTopic(CreditEvent.TOPIC, 3, (short) 1); }

    @Scheduled(fixedDelayString = "${credit.outbox.delay:2000}")
    void publishCommittedRows() {
        var events = db.query("SELECT * FROM credit_outbox ORDER BY sequence_id FETCH FIRST 50 ROWS ONLY",
                (rs, i) -> new Event(rs.getLong("sequence_id"), rs.getString("reference"), rs.getString("payload")));
        for (var event : events) {
            try {
                kafka.send(CreditEvent.TOPIC, event.reference(), event.payload()).get(15, TimeUnit.SECONDS);
                db.update("DELETE FROM credit_outbox WHERE sequence_id = ?", event.id());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                LoggerFactory.getLogger(getClass()).warn("Outbox row {} retained for retry: {}", event.id(), e.toString());
                return;
            }
        }
    }
}
