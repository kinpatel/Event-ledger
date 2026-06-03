package com.eventledger.account;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.eventledger.account.controller.AccountController;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class TraceIdLoggingTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void accountServiceLogLinesIncludeForwardedTraceId() throws Exception {
        String expectedTraceId = "abc123def456abc123def456abc12345";

        Logger logger = (Logger) LoggerFactory.getLogger(AccountController.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            mockMvc.perform(post("/accounts/acct-log/transactions")
                            .header("X-Trace-Id", expectedTraceId)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"eventId":"evt-log-trace-001","type":"CREDIT",
                                     "amount":75.00,"eventTimestamp":"2026-05-15T14:00:00Z"}
                                    """))
                    .andExpect(status().isCreated());

            assertThat(appender.list)
                    .isNotEmpty()
                    .allSatisfy(event ->
                            assertThat(event.getMDCPropertyMap())
                                    .containsEntry("traceId", expectedTraceId));
        } finally {
            logger.detachAppender(appender);
        }
    }
}
