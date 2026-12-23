package com.obs.incident.api;

import com.obs.incident.api.dto.AlertmanagerPayload;
import com.obs.incident.api.dto.WebhookResult;
import com.obs.incident.api.error.UnauthorizedException;
import com.obs.incident.service.AlertWebhookService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/webhooks")
public class WebhookController {

    private final AlertWebhookService alertWebhookService;
    private final String webhookToken;

    public WebhookController(AlertWebhookService alertWebhookService,
                             @Value("${app.webhook.token:}") String webhookToken) {
        this.alertWebhookService = alertWebhookService;
        this.webhookToken = webhookToken;
    }

    @PostMapping("/alertmanager")
    public WebhookResult alertmanager(
            @RequestHeader(value = "X-Webhook-Token", required = false) String providedToken,
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody AlertmanagerPayload payload) {
        String token = resolveToken(providedToken, authorization);
        if (webhookToken != null && !webhookToken.isBlank()
                && (token == null || !webhookToken.equals(token))) {
            throw new UnauthorizedException("Invalid webhook token");
        }
        return alertWebhookService.process(payload);
    }

    /**
     * Accepts the shared token via X-Webhook-Token or Authorization: Bearer.
     * Alertmanager's webhook_config http_config supports authorization credentials
     * across versions and can therefore deliver the token as a bearer credential.
     */
    private String resolveToken(String providedToken, String authorization) {
        if (providedToken != null && !providedToken.isBlank()) {
            return providedToken;
        }
        if (authorization != null && authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return authorization.substring(7).trim();
        }
        return null;
    }
}
