package com.eventledger.gateway;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.Map;

import com.github.tomakehurst.wiremock.client.WireMock;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class IntegrationTest {

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("account.service.url", wireMock::baseUrl);
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @BeforeEach
    void setUp() {
        wireMock.stubFor(WireMock.post(WireMock.urlPathMatching("/accounts/.*/transactions"))
                .willReturn(WireMock.aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"status\":\"applied\"}")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void postEventAppliesTransactionAndReturns201() {
        var request = Map.of(
                "eventId", "evt-integration-001",
                "accountId", "acct-456",
                "type", "CREDIT",
                "amount", 250.00,
                "currency", "USD",
                "eventTimestamp", "2026-05-15T14:00:00Z"
        );

        ResponseEntity<Map> response = restTemplate.postForEntity("/events", request, Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).containsEntry("eventId", "evt-integration-001");
        assertThat(response.getBody()).containsEntry("status", "APPLIED");

        wireMock.verify(1, WireMock.postRequestedFor(WireMock.urlPathMatching("/accounts/acct-456/transactions")));
    }
}
