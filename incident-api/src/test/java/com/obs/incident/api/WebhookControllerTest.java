package com.obs.incident.api;

import com.obs.incident.api.dto.WebhookResult;
import com.obs.incident.service.AlertWebhookService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(WebhookController.class)
class WebhookControllerTest {

    private static final String PAYLOAD = "{\"alerts\":[]}";

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private AlertWebhookService alertWebhookService;

    @Test
    void rejectsMissingToken() throws Exception {
        mockMvc.perform(post("/api/webhooks/alertmanager")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(PAYLOAD))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
        verifyNoInteractions(alertWebhookService);
    }

    @Test
    void acceptsXWebhookTokenHeader() throws Exception {
        when(alertWebhookService.process(any())).thenReturn(new WebhookResult(0, 0, 0, 0, 0));

        mockMvc.perform(post("/api/webhooks/alertmanager")
                        .header("X-Webhook-Token", "dev-webhook-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(PAYLOAD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.processed").value(0));
        verify(alertWebhookService).process(any());
    }

    @Test
    void acceptsBearerTokenForAlertmanagerWebhookConfig() throws Exception {
        when(alertWebhookService.process(any())).thenReturn(new WebhookResult(0, 0, 0, 0, 0));

        mockMvc.perform(post("/api/webhooks/alertmanager")
                        .header("Authorization", "Bearer dev-webhook-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(PAYLOAD))
                .andExpect(status().isOk());
        verify(alertWebhookService).process(any());
    }

    @Test
    void rejectsInvalidBearerToken() throws Exception {
        mockMvc.perform(post("/api/webhooks/alertmanager")
                        .header("Authorization", "Bearer wrong-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(PAYLOAD))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(alertWebhookService);
    }
}
