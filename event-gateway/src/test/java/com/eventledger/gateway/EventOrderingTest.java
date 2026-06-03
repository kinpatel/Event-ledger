package com.eventledger.gateway;

import com.eventledger.gateway.repository.EventRepository;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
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

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class EventOrderingTest {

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

    @BeforeEach
    void setUp() {
        eventRepository.deleteAll();
        wireMock.stubFor(WireMock.post(WireMock.urlPathMatching("/accounts/.*/transactions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"status\":\"applied\"}")));
    }

    @Test
    void eventsReturnedSortedByEventTimestampNotArrivalOrder() throws Exception {
        // Arrive in order: evt-mid, evt-old, evt-new — but timestamps are out of sequence
        submitEvent("evt-mid", "2026-05-15T14:01:00Z");
        submitEvent("evt-old", "2026-05-15T14:00:00Z");
        submitEvent("evt-new", "2026-05-15T14:02:00Z");

        mockMvc.perform(get("/events").param("account", "acct-ordering"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].eventId").value("evt-old"))
                .andExpect(jsonPath("$[1].eventId").value("evt-mid"))
                .andExpect(jsonPath("$[2].eventId").value("evt-new"));
    }

    private void submitEvent(String eventId, String timestamp) throws Exception {
        String payload = String.format("""
                {"eventId":"%s","accountId":"acct-ordering","type":"CREDIT",
                 "amount":10.00,"currency":"USD","eventTimestamp":"%s"}
                """, eventId, timestamp);
        mockMvc.perform(post("/events").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isCreated());
    }
}
