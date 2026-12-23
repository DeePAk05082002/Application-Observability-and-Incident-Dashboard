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
            @RequestBody AlertmanagerPayload payload) {
        if (webhookToken != null && !webhookToken.isBlank()
                && (providedToken == null || !webhookToken.equals(providedToken))) {
            throw new UnauthorizedException("Invalid webhook token");
        }
        return alertWebhookService.process(payload);
    }
}
