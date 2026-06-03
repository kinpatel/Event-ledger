package com.eventledger.gateway;

import com.eventledger.gateway.model.Event;
import com.eventledger.gateway.model.EventStatus;
import com.eventledger.gateway.model.EventType;
import com.eventledger.gateway.repository.EventRepository;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class CircuitBreakerTest {

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("account.service.url", wireMock::baseUrl);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @BeforeEach
    void setUp() {
        eventRepository.deleteAll();
        circuitBreakerRegistry.circuitBreaker("accountService").reset();
    }

    @Test
    void circuitOpensAfterFailureThresholdAndReadEndpointsRemainAvailable() throws Exception {
        // Step 1: Save one event successfully so GET /events/{id} has data
        wireMock.stubFor(WireMock.post(WireMock.urlPathMatching("/accounts/.*/transactions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"status\":\"applied\"}")));

        mockMvc.perform(post("/events").contentType(MediaType.APPLICATION_JSON)
                        .content(payload("evt-known")))
                .andExpect(status().isCreated());

        // Step 2: Switch Account Service to fail with 500
        wireMock.resetAll();
        wireMock.stubFor(WireMock.post(WireMock.urlPathMatching("/accounts/.*/transactions"))
                .willReturn(WireMock.aResponse().withStatus(500)));

        // Step 3: Fill the sliding window with failures (window=5, threshold=60% → needs 3/5 failures)
        for (int i = 1; i <= 5; i++) {
            mockMvc.perform(post("/events").contentType(MediaType.APPLICATION_JSON)
                    .content(payload("evt-fail-" + i)));
        }

        // Step 4: Circuit is open — next POST fast-fails with 503
        mockMvc.perform(post("/events").contentType(MediaType.APPLICATION_JSON)
                        .content(payload("evt-after-open")))
                .andExpect(status().isServiceUnavailable());

        // Step 5: GET /events/{id} still works — Gateway serves from its own H2 data
        mockMvc.perform(get("/events/evt-known"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventId").value("evt-known"));
    }

    @Test
    void circuitBreakerStateReportedInHealthEndpoint() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components.circuitBreakers").exists())
                .andExpect(jsonPath("$.components.circuitBreakers.details.accountService").exists())
                .andExpect(jsonPath("$.components.circuitBreakers.details.accountService.details.state").value("CLOSED"));
    }

    private String payload(String eventId) {
        return String.format("""
                {"eventId":"%s","accountId":"acct-cb","type":"CREDIT",
                 "amount":10.00,"currency":"USD","eventTimestamp":"2026-05-15T14:00:00Z"}
                """, eventId);
    }
}
