package dev.yosa.ebank.credit;

import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class TelegramTools {
    private final Credits credits;
    private final TelegramLinks links;
    private final Validator validator;
    TelegramTools(Credits credits, TelegramLinks links, Validator validator) {
        this.credits = credits; this.links = links; this.validator = validator;
    }

    @Bean
    ToolCallbackProvider telegramToolProvider() {
        return MethodToolCallbackProvider.builder().toolObjects(this).build();
    }

    @Tool(name = "link_telegram", description = "Redeem a one-time Angular linking code for the verified Telegram sender")
    public String link(long telegramId, UUID code) {
        return telegramId > 0 && links.redeem(telegramId, code.toString())
                ? "Compte Telegram associé." : "Code invalide, expiré ou compte déjà associé à une autre identité.";
    }

    record Submission(String reference, String message) {}

    @Tool(name = "submit_credit", description = "Submit a credit request after explicit Telegram confirmation")
    public Submission submit(long telegramId, BigDecimal amount, int durationMonths, UUID confirmationId) {
        var owner = links.owner(telegramId);
        if (owner == null) return new Submission(null, "Associez d’abord votre compte avec /lier CODE.");
        var deposit = new Credits.Deposit(amount, durationMonths);
        if (confirmationId == null || !validator.validate(deposit).isEmpty())
            return new Submission(null, "Montant ou durée invalide.");
        var request = credits.submit(owner, deposit, Credits.Channel.TELEGRAM, confirmationId);
        return new Submission(request.reference(), "Demande enregistrée. Référence : " + request.reference());
    }

    @Tool(name = "credit_status", description = "Look up a request owned by the verified Telegram sender")
    public String status(long telegramId, String reference) {
        var owner = links.owner(telegramId);
        if (owner == null) return "Associez d’abord votre compte avec /lier CODE.";
        try {
            var request = credits.own(owner, reference);
            var status = switch (request.status()) {
                case PENDING -> "En attente";
                case ACCEPTED -> "Acceptée";
                case REFUSED -> "Refusée";
            };
            return request.reference() + " : " + status;
        } catch (ResponseStatusException e) { return "Demande introuvable."; }
    }
}
