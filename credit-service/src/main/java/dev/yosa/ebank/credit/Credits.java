package dev.yosa.ebank.credit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.yosa.ebank.contract.CreditEvent;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class Credits {
    enum Status { PENDING, ACCEPTED, REFUSED }
    enum Channel { ANGULAR, TELEGRAM }
    record Deposit(@NotNull @DecimalMin("1") @DecimalMax("100000000") @Digits(integer = 9, fraction = 2) BigDecimal amount,
                   @NotNull @Min(1) @Max(360) Integer durationMonths) {}
    record Decision(@NotNull Status status, @NotBlank @Size(max = 500) String reason) {}
    record Request(String reference, BigDecimal amount, int durationMonths, Channel channel, Status status,
                   Instant submittedAt, Instant decidedAt, String reason) {}
    record Dashboard(long pending, long accepted, long refused, Double averageDecisionSeconds) {}

    private final JdbcTemplate db;
    private final ObjectMapper json;
    Credits(JdbcTemplate db, ObjectMapper json) { this.db = db; this.json = json; }

    @Transactional
    public Request submit(String customer, Deposit deposit, Channel channel, UUID retryKey) {
        if (retryKey != null) {
            var existing = db.query("SELECT * FROM credit_request WHERE customer_id = ? AND retry_key = ?", Credits::map, customer, retryKey);
            if (!existing.isEmpty()) return existing.getFirst();
        }
        String reference = "CR-" + UUID.randomUUID();
        db.update("""
                INSERT INTO credit_request(reference, customer_id, amount, duration_months, channel, status, submitted_at, retry_key)
                VALUES (?, ?, ?, ?, ?, 'PENDING', ?, ?)
                """, reference, customer, deposit.amount(), deposit.durationMonths(), channel.name(), now(), retryKey);
        var request = own(customer, reference);
        enqueue(request, customer, CreditEvent.Type.CREATED, request.submittedAt());
        return request;
    }

    @Transactional
    public Request decide(String advisor, String reference, Decision decision) {
        if (decision.status() == Status.PENDING) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Décision invalide");
        var owners = db.queryForList("SELECT customer_id FROM credit_request WHERE reference = ?", String.class, reference);
        if (owners.isEmpty()) throw missing();
        int updated = db.update("""
                UPDATE credit_request SET status = ?, reason = ?, advisor_id = ?, decided_at = ?
                WHERE reference = ? AND status = 'PENDING'
                """, decision.status().name(), decision.reason().strip(), advisor, now(), reference);
        if (updated == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Demande déjà traitée");
        var request = own(owners.getFirst(), reference);
        enqueue(request, owners.getFirst(), CreditEvent.Type.DECIDED, request.decidedAt());
        return request;
    }

    public Request own(String customer, String reference) {
        return db.query("SELECT * FROM credit_request WHERE customer_id = ? AND reference = ?", Credits::map, customer, reference)
                .stream().findFirst().orElseThrow(Credits::missing);
    }

    public List<Request> mine(String customer) {
        return db.query("SELECT * FROM credit_request WHERE customer_id = ? ORDER BY submitted_at DESC", Credits::map, customer);
    }

    public List<Request> list(Instant from, Instant until) {
        if (from != null && until != null && !from.isBefore(until))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Période invalide");
        var args = new ArrayList<>();
        var query = new StringBuilder("SELECT * FROM credit_request WHERE 1=1");
        if (from != null) { query.append(" AND submitted_at >= ?"); args.add(from.atOffset(ZoneOffset.UTC)); }
        if (until != null) { query.append(" AND submitted_at < ?"); args.add(until.atOffset(ZoneOffset.UTC)); }
        return db.query(query.append(" ORDER BY submitted_at DESC").toString(), Credits::map, args.toArray());
    }

    public Dashboard dashboard(Instant from, Instant until) {
        long pending = 0, accepted = 0, refused = 0;
        double totalSeconds = 0;
        for (var request : list(from, until)) {
            switch (request.status()) {
                case PENDING -> pending++;
                case ACCEPTED -> accepted++;
                case REFUSED -> refused++;
            }
            if (request.decidedAt() != null)
                totalSeconds += Duration.between(request.submittedAt(), request.decidedAt()).toMillis() / 1000.0;
        }
        long decided = accepted + refused;
        return new Dashboard(pending, accepted, refused, decided == 0 ? null : totalSeconds / decided);
    }

    private void enqueue(Request request, String customer, CreditEvent.Type type, Instant at) {
        var event = new CreditEvent(UUID.randomUUID(), type, request.reference(), customer, request.channel().name(),
                request.status().name(), request.reason(), at);
        try {
            db.update("INSERT INTO credit_outbox(reference, payload) VALUES (?, ?)", request.reference(), json.writeValueAsString(event));
        } catch (JsonProcessingException e) { throw new IllegalStateException("Credit event encoding failed", e); }
    }

    private static OffsetDateTime now() { return OffsetDateTime.now(ZoneOffset.UTC); }
    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Demande introuvable"); }
    private static Request map(ResultSet rs, int row) throws SQLException {
        var decided = rs.getObject("decided_at", OffsetDateTime.class);
        return new Request(rs.getString("reference"), rs.getBigDecimal("amount"), rs.getInt("duration_months"),
                Channel.valueOf(rs.getString("channel")), Status.valueOf(rs.getString("status")),
                rs.getObject("submitted_at", OffsetDateTime.class).toInstant(), decided == null ? null : decided.toInstant(), rs.getString("reason"));
    }
}
