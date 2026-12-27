package dev.yosa.ebank.credit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class TelegramLinks {
    record LinkCode(String code, OffsetDateTime expiresAt) {}
    private final JdbcTemplate db;
    TelegramLinks(JdbcTemplate db) { this.db = db; }

    @Transactional
    public LinkCode issue(String customer) {
        var now = OffsetDateTime.now(ZoneOffset.UTC);
        db.update("DELETE FROM telegram_link_code WHERE customer_id = ? OR expires_at <= ?", customer, now);
        var code = UUID.randomUUID().toString();
        var expiry = now.plusMinutes(5);
        db.update("INSERT INTO telegram_link_code (code_hash, customer_id, expires_at) VALUES (?, ?, ?)", hash(code), customer, expiry);
        return new LinkCode(code, expiry);
    }

    @Transactional
    public boolean redeem(long telegramId, String code) {
        var hash = hash(code);
        var customer = db.queryForList("""
                SELECT customer_id FROM telegram_link_code WHERE code_hash = ? AND expires_at > ? FOR UPDATE
                """, String.class, hash, OffsetDateTime.now(ZoneOffset.UTC)).stream().findFirst();
        if (customer.isEmpty()) return false;
        var existingOwner = owner(telegramId);
        if (existingOwner != null && !existingOwner.equals(customer.get())) return false;
        if (existingOwner == null && !db.queryForList("SELECT telegram_id FROM telegram_identity WHERE customer_id = ?",
                Long.class, customer.get()).isEmpty()) return false;
        if (existingOwner == null)
            db.update("INSERT INTO telegram_identity (telegram_id, customer_id) VALUES (?, ?)", telegramId, customer.get());
        db.update("DELETE FROM telegram_link_code WHERE code_hash = ?", hash);
        return true;
    }

    String owner(long telegramId) {
        return db.queryForList("SELECT customer_id FROM telegram_identity WHERE telegram_id = ?", String.class, telegramId)
                .stream().findFirst().orElse(null);
    }

    private static String hash(String code) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
