package com.eventledger.gateway;

import com.eventledger.gateway.controller.EventController;
import com.eventledger.gateway.service.EventService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(EventController.class)
class EventValidationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private EventService eventService;

    private static final String VALID = """
            {"eventId":"evt-001","accountId":"acct-123","type":"CREDIT",
             "amount":100.00,"currency":"USD","eventTimestamp":"2026-05-15T14:00:00Z"}
            """;

    @Test
    void rejectsMissingEventId() throws Exception {
        mockMvc.perform(post("/events").contentType(MediaType.APPLICATION_JSON).content("""
                {"accountId":"acct-123","type":"CREDIT","amount":100.00,
                 "currency":"USD","eventTimestamp":"2026-05-15T14:00:00Z"}
                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsMissingAccountId() throws Exception {
        mockMvc.perform(post("/events").contentType(MediaType.APPLICATION_JSON).content("""
                {"eventId":"evt-001","type":"CREDIT","amount":100.00,
                 "currency":"USD","eventTimestamp":"2026-05-15T14:00:00Z"}
                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsZeroAmount() throws Exception {
        mockMvc.perform(post("/events").contentType(MediaType.APPLICATION_JSON).content("""
                {"eventId":"evt-001","accountId":"acct-123","type":"CREDIT",
                 "amount":0,"currency":"USD","eventTimestamp":"2026-05-15T14:00:00Z"}
                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsNegativeAmount() throws Exception {
        mockMvc.perform(post("/events").contentType(MediaType.APPLICATION_JSON).content("""
                {"eventId":"evt-001","accountId":"acct-123","type":"CREDIT",
                 "amount":-50.00,"currency":"USD","eventTimestamp":"2026-05-15T14:00:00Z"}
                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsUnknownType() throws Exception {
        mockMvc.perform(post("/events").contentType(MediaType.APPLICATION_JSON).content("""
                {"eventId":"evt-001","accountId":"acct-123","type":"TRANSFER",
                 "amount":100.00,"currency":"USD","eventTimestamp":"2026-05-15T14:00:00Z"}
                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsInvalidTimestamp() throws Exception {
        mockMvc.perform(post("/events").contentType(MediaType.APPLICATION_JSON).content("""
                {"eventId":"evt-001","accountId":"acct-123","type":"CREDIT",
                 "amount":100.00,"currency":"USD","eventTimestamp":"not-a-date"}
                """))
                .andExpect(status().isBadRequest());
    }
}
