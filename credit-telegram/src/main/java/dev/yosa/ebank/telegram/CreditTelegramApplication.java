package dev.yosa.ebank.telegram;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import org.telegram.telegrambots.bots.TelegramLongPollingBot;
import org.telegram.telegrambots.meta.TelegramBotsApi;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.generics.BotSession;
import org.telegram.telegrambots.updatesreceivers.DefaultBotSession;

@SpringBootApplication
public class CreditTelegramApplication {
    public static void main(String[] args) { SpringApplication.run(CreditTelegramApplication.class, args); }
}

@Component
class CreditPollingBot extends TelegramLongPollingBot {
    private final String username;
    private final CreditConversation conversation;
    private BotSession session;

    CreditPollingBot(@Value("${credit.telegram.token}") String token, @Value("${credit.telegram.username}") String username,
                     CreditConversation conversation) {
        super(token);
        Assert.hasText(token, "TELEGRAM_BOT_TOKEN is required");
        Assert.hasText(username, "TELEGRAM_BOT_USERNAME is required");
        this.username = username;
        this.conversation = conversation;
    }

    @PostConstruct void start() throws TelegramApiException {
        session = new TelegramBotsApi(DefaultBotSession.class).registerBot(this);
    }

    @PreDestroy void stop() { if (session != null) session.stop(); }

    @Override public String getBotUsername() { return username; }

    @Override public void onUpdateReceived(Update update) {
        if (!update.hasMessage()) return;
        var message = update.getMessage();
        if (!message.isUserMessage() || !message.hasText() || message.getFrom() == null || Boolean.TRUE.equals(message.getFrom().getIsBot())) return;
        String reply = conversation.reply(message.getFrom().getId(), message.getText());
        try {
            execute(SendMessage.builder().chatId(message.getChatId().toString()).text(reply).build());
        } catch (TelegramApiException e) {
            LoggerFactory.getLogger(getClass()).warn("Telegram reply failed ({})", e.getClass().getSimpleName());
        }
    }
}
