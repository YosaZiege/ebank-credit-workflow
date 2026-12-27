package dev.yosa.ebank.credit;

import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/credit")
class CreditController {
    private final Credits credits;
    private final TelegramLinks links;
    CreditController(Credits credits, TelegramLinks links) { this.credits = credits; this.links = links; }

    @PostMapping("/client/telegram-link")
    @ResponseStatus(HttpStatus.CREATED)
    TelegramLinks.LinkCode telegramLink(@AuthenticationPrincipal Jwt actor) { return links.issue(actor.getSubject()); }

    @PostMapping("/client/requests")
    @ResponseStatus(HttpStatus.CREATED)
    Credits.Request deposit(@AuthenticationPrincipal Jwt actor, @Valid @RequestBody Credits.Deposit body) {
        return credits.submit(actor.getSubject(), body, Credits.Channel.ANGULAR, null);
    }

    @GetMapping("/client/requests")
    List<Credits.Request> mine(@AuthenticationPrincipal Jwt actor) { return credits.mine(actor.getSubject()); }

    @GetMapping("/client/requests/{reference}")
    Credits.Request own(@AuthenticationPrincipal Jwt actor, @PathVariable String reference) {
        return credits.own(actor.getSubject(), reference);
    }

    @GetMapping("/advisor/requests")
    List<Credits.Request> requests(@RequestParam(required = false) Instant from, @RequestParam(required = false) Instant until) {
        return credits.list(from, until);
    }

    @GetMapping("/advisor/dashboard")
    Credits.Dashboard dashboard(@RequestParam(required = false) Instant from, @RequestParam(required = false) Instant until) {
        return credits.dashboard(from, until);
    }

    @PostMapping("/advisor/requests/{reference}/decision")
    Credits.Request decide(@AuthenticationPrincipal Jwt actor, @PathVariable String reference, @Valid @RequestBody Credits.Decision body) {
        return credits.decide(actor.getSubject(), reference, body);
    }
}
