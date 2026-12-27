package dev.yosa.ebank.telegram;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class CreditConversation {
    private record Draft(UUID id, Instant expiry, BigDecimal amount, Integer duration) {}
    private static final String HELP = "/lier CODE — associer le compte\n/credit — nouvelle demande\n/statut REFERENCE — suivre une demande\n/annuler — quitter";
    private final Map<Long, Draft> drafts = new HashMap<>();
    private final CreditMcpClient mcp;
    CreditConversation(CreditMcpClient mcp) { this.mcp = mcp; }

    synchronized String reply(long sender, String text) {
        var now = Instant.now();
        drafts.values().removeIf(draft -> !draft.expiry().isAfter(now));
        String input = text.strip();
        String[] command = input.split("\\s+", 2);
        String verb = command[0].toLowerCase(Locale.ROOT);
        String arg = command.length == 2 ? command[1] : "";
        Draft draft = drafts.get(sender);
        try {
            return switch (verb) {
                case "/start", "/aide" -> HELP;
                case "/lier" -> link(sender, arg);
                case "/statut" -> arg.matches("CR-[0-9a-fA-F-]{36}")
                        ? mcp.call("credit_status", Map.of("telegramId", sender, "reference", arg)) : "Usage : /statut CR-…";
                case "/annuler" -> { drafts.remove(sender); yield "Brouillon abandonné."; }
                case "/credit" -> {
                    drafts.put(sender, new Draft(UUID.randomUUID(), now.plusSeconds(600), null, null));
                    yield "Quel est le montant souhaité en MAD ?";
                }
                case "/confirmer" -> confirm(sender, draft, arg);
                default -> collect(sender, input, draft);
            };
        } catch (RuntimeException e) {
            return "Service indisponible. Réessayez la dernière commande. Le brouillon expire après dix minutes.";
        }
    }

    private String link(long sender, String code) {
        if (!code.matches("(?i)[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")) return "Usage : /lier CODE (depuis Angular)";
        return mcp.call("link_telegram", Map.of("telegramId", sender, "code", code));
    }

    private String confirm(long sender, Draft draft, String arg) {
        if (draft == null || draft.duration() == null || !draft.id().toString().equals(arg))
            return "Aucun récapitulatif actif ne correspond. Utilisez /credit ou la commande affichée.";
        String result = mcp.call("submit_credit", Map.of("telegramId", sender, "amount", draft.amount(),
                "durationMonths", draft.duration(), "confirmationId", draft.id().toString()));
        drafts.remove(sender);
        return result;
    }

    private String collect(long sender, String input, Draft draft) {
        if (draft == null) return HELP;
        if (draft.amount() == null) {
            if (!input.matches("[0-9]{1,9}([.,][0-9]{1,2})?")) return "Entrez un montant entre 1 et 100 000 000 MAD (deux décimales maximum).";
            BigDecimal amount = new BigDecimal(input.replace(',', '.'));
            if (amount.compareTo(BigDecimal.ONE) < 0 || amount.compareTo(new BigDecimal("100000000")) > 0)
                return "Entrez un montant entre 1 et 100 000 000 MAD.";
            drafts.put(sender, new Draft(draft.id(), draft.expiry(), amount, null));
            return "Quelle durée souhaitez-vous, en mois (1 à 360) ?";
        }
        if (draft.duration() == null) {
            if (!input.matches("[0-9]{1,3}") || Integer.parseInt(input) < 1 || Integer.parseInt(input) > 360)
                return "Entrez un nombre entier de mois, entre 1 et 360.";
            draft = new Draft(draft.id(), draft.expiry(), draft.amount(), Integer.parseInt(input));
            drafts.put(sender, draft);
        }
        return "Récapitulatif : " + draft.amount().toPlainString() + " MAD sur " + draft.duration()
                + " mois.\nPour envoyer : /confirmer " + draft.id() + "\nPour abandonner : /annuler";
    }
}
