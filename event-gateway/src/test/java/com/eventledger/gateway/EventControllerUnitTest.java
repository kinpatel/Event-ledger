package com.eventledger.gateway;

import com.eventledger.gateway.exception.ServiceUnavailableException;
import com.eventledger.gateway.model.Event;
import com.eventledger.gateway.model.EventStatus;
import com.eventledger.gateway.model.EventType;
import com.eventledger.gateway.controller.EventController;
import com.eventledger.gateway.service.EventService;
import com.eventledger.gateway.service.ProcessEventResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(EventController.class)
class EventControllerUnitTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private EventService eventService;

    private static final String VALID_PAYLOAD = """
            {"eventId":"evt-001","accountId":"acct-123","type":"CREDIT",
             "amount":100.00,"currency":"USD","eventTimestamp":"2026-05-15T14:00:00Z"}
            """;

    @Test
    void newEventReturns201() throws Exception {
        when(eventService.processEvent(any()))
                .thenReturn(new ProcessEventResult(buildEvent(), false));

        mockMvc.perform(post("/events").contentType(MediaType.APPLICATION_JSON).content(VALID_PAYLOAD))
                .andExpect(status().isCreated());
    }

    @Test
    void duplicateEventReturns200() throws Exception {
        when(eventService.processEvent(any()))
                .thenReturn(new ProcessEventResult(buildEvent(), true));

        mockMvc.perform(post("/events").contentType(MediaType.APPLICATION_JSON).content(VALID_PAYLOAD))
                .andExpect(status().isOk());
    }

    @Test
    void serviceUnavailableExceptionReturns503() throws Exception {
        when(eventService.processEvent(any()))
                .thenThrow(new ServiceUnavailableException("account service unavailable, please retry later"));

        mockMvc.perform(post("/events").contentType(MediaType.APPLICATION_JSON).content(VALID_PAYLOAD))
                .andExpect(status().isServiceUnavailable());
    }

    private Event buildEvent() {
        Event e = new Event();
        e.setEventId("evt-001");
        e.setAccountId("acct-123");
        e.setType(EventType.CREDIT);
        e.setAmount(new BigDecimal("100.00"));
        e.setCurrency("USD");
        e.setEventTimestamp(Instant.parse("2026-05-15T14:00:00Z"));
        e.setReceivedAt(Instant.now());
        e.setStatus(EventStatus.APPLIED);
        return e;
    }
}
