package com.eventledger.gateway;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.eventledger.gateway.controller.EventController;
import com.eventledger.gateway.repository.EventRepository;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class TracesPropagationTest {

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
    void traceIdHeaderIsPropagatedToAccountService() throws Exception {
        mockMvc.perform(post("/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"eventId":"evt-trace-001","accountId":"acct-trace","type":"CREDIT",
                                 "amount":100.00,"currency":"USD","eventTimestamp":"2026-05-15T14:00:00Z"}
                                """))
                .andExpect(status().isCreated());

        wireMock.verify(WireMock.postRequestedFor(
                WireMock.urlPathMatching("/accounts/.*/transactions"))
                .withHeader("X-Trace-Id", WireMock.matching(".+")));
    }

    @Test
    void gatewayLogLinesIncludeTraceId() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(EventController.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            mockMvc.perform(post("/events")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"eventId":"evt-log-001","accountId":"acct-log","type":"CREDIT",
                                     "amount":50.00,"currency":"USD","eventTimestamp":"2026-05-15T14:00:00Z"}
                                    """))
                    .andExpect(status().isCreated());

            assertThat(appender.list)
                    .isNotEmpty()
                    .allSatisfy(event ->
                            assertThat(event.getMDCPropertyMap())
                                    .containsKey("traceId")
                                    .extractingByKey("traceId")
                                    .asString()
                                    .isNotBlank());
        } finally {
            logger.detachAppender(appender);
        }
    }
}
