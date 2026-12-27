package dev.yosa.ebank.telegram;

import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class CreditConversationTest {
    private final CreditMcpClient tools = mock(CreditMcpClient.class);
    private final CreditConversation bot = new CreditConversation(tools);

    @Test void abandonedDraftDoesNotSubmitAndCannotBeConfirmedLater() {
        String confirmation = draft(42);
        bot.reply(42, "/annuler");
        assertThat(bot.reply(42, confirmation)).contains("Aucun récapitulatif");
        verifyNoInteractions(tools);
    }

    @Test void onlyTheSameSenderCanConfirmAndTransientFailureRetainsRetryId() {
        String confirmation = draft(42);
        assertThat(bot.reply(99, confirmation)).contains("Aucun récapitulatif");
        verifyNoInteractions(tools);
        String id = confirmation.substring("/confirmer ".length());
        var args = Map.<String, Object>of("telegramId", 42L, "amount", new BigDecimal("18500.50"),
                "durationMonths", 24, "confirmationId", id);
        when(tools.call("submit_credit", args)).thenThrow(new IllegalStateException()).thenReturn("Référence : CR-test");
        assertThat(bot.reply(42, confirmation)).contains("Service indisponible");
        assertThat(bot.reply(42, confirmation)).contains("CR-test");
        assertThat(bot.reply(42, confirmation)).contains("Aucun récapitulatif");
        verify(tools, times(2)).call("submit_credit", args);
    }

    private String draft(long sender) {
        bot.reply(sender, "/credit");
        bot.reply(sender, "18500,50");
        return bot.reply(sender, "24").lines().filter(line -> line.contains("/confirmer "))
                .findFirst().orElseThrow().substring("Pour envoyer : ".length());
    }
}
