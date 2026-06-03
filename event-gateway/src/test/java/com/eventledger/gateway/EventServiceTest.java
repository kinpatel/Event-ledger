package com.eventledger.gateway;

import com.eventledger.gateway.exception.ServiceUnavailableException;
import com.eventledger.gateway.model.*;
import com.eventledger.gateway.repository.EventRepository;
import com.eventledger.gateway.service.AccountServiceClient;
import com.eventledger.gateway.service.EventService;
import com.eventledger.gateway.service.ProcessEventResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EventServiceTest {

    @Mock
    private EventRepository eventRepository;

    @Mock
    private AccountServiceClient accountServiceClient;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private MeterRegistry meterRegistry;

    @InjectMocks
    private EventService eventService;

    private void stubCounter() {
        Counter counter = mock(Counter.class);
        when(meterRegistry.counter(anyString(), any(String[].class))).thenReturn(counter);
    }

    @Test
    void duplicateEventReturnsCachedEventWithoutCallingAccountService() {
        stubCounter();
        Event existing = buildEvent("evt-001", EventStatus.APPLIED);
        when(eventRepository.findById("evt-001")).thenReturn(Optional.of(existing));

        ProcessEventResult result = eventService.processEvent(buildRequest("evt-001"));

        assertThat(result.isDuplicate()).isTrue();
        assertThat(result.event()).isSameAs(existing);
        verify(accountServiceClient, never()).applyTransaction(any(), any());
    }

    @Test
    void newEventIsSavedAndForwardedToAccountService() {
        stubCounter();
        when(eventRepository.findById("evt-new")).thenReturn(Optional.empty());
        when(eventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        ProcessEventResult result = eventService.processEvent(buildRequest("evt-new"));

        assertThat(result.isDuplicate()).isFalse();
        assertThat(result.event().getStatus()).isEqualTo(EventStatus.APPLIED);
        verify(accountServiceClient).applyTransaction(eq("acct-123"), any());
    }

    @Test
    void serviceUnavailableExceptionPropagatesFromAccountServiceClient() {
        stubCounter();
        when(eventRepository.findById("evt-fail")).thenReturn(Optional.empty());
        when(eventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        doThrow(new ServiceUnavailableException("down"))
                .when(accountServiceClient).applyTransaction(any(), any());

        assertThrows(ServiceUnavailableException.class,
                () -> eventService.processEvent(buildRequest("evt-fail")));
    }

    private EventRequest buildRequest(String eventId) {
        EventRequest req = new EventRequest();
        req.setEventId(eventId);
        req.setAccountId("acct-123");
        req.setType("CREDIT");
        req.setAmount(new BigDecimal("100.00"));
        req.setCurrency("USD");
        req.setEventTimestamp(Instant.parse("2026-05-15T14:00:00Z"));
        return req;
    }

    private Event buildEvent(String eventId, EventStatus status) {
        Event e = new Event();
        e.setEventId(eventId);
        e.setAccountId("acct-123");
        e.setType(EventType.CREDIT);
        e.setAmount(new BigDecimal("100.00"));
        e.setCurrency("USD");
        e.setEventTimestamp(Instant.parse("2026-05-15T14:00:00Z"));
        e.setReceivedAt(Instant.now());
        e.setStatus(status);
        return e;
    }
}
