package com.eventledger.gateway.service;

import com.eventledger.gateway.exception.ServiceUnavailableException;
import com.eventledger.gateway.model.*;
import com.eventledger.gateway.repository.EventRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class EventService {

    private static final Logger log = LoggerFactory.getLogger(EventService.class);

    private final EventRepository eventRepository;
    private final AccountServiceClient accountServiceClient;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;

    public EventService(EventRepository eventRepository,
                        AccountServiceClient accountServiceClient,
                        ObjectMapper objectMapper,
                        MeterRegistry meterRegistry) {
        this.eventRepository = eventRepository;
        this.accountServiceClient = accountServiceClient;
        this.objectMapper = objectMapper;
        this.meterRegistry = meterRegistry;
    }

    @Transactional(noRollbackFor = ServiceUnavailableException.class)
    public ProcessEventResult processEvent(EventRequest request) {
        log.info("processEvent entry: eventId={} accountId={} type={} amount={}",
                request.getEventId(), request.getAccountId(), request.getType(), request.getAmount());

        Optional<Event> existing = eventRepository.findById(request.getEventId());
        if (existing.isPresent() && existing.get().getStatus() != EventStatus.FAILED) {
            log.info("processEvent duplicate detected: eventId={} returning existing event", request.getEventId());
            meterRegistry.counter("events.processed", "type", request.getType(), "status", "duplicate").increment();
            return new ProcessEventResult(existing.get(), true);
        }

        Event event = existing.orElseGet(Event::new);
        event.setEventId(request.getEventId());
        event.setAccountId(request.getAccountId());
        event.setType(EventType.valueOf(request.getType()));
        event.setAmount(request.getAmount());
        event.setCurrency(request.getCurrency());
        event.setEventTimestamp(request.getEventTimestamp());
        event.setMetadata(serializeMetadata(request));
        if (event.getReceivedAt() == null) event.setReceivedAt(Instant.now());
        event.setStatus(EventStatus.PENDING);
        event = eventRepository.save(event);
        log.info("processEvent saved PENDING: eventId={}", event.getEventId());

        TransactionRequest txRequest = new TransactionRequest(
                event.getEventId(),
                event.getType().name(),
                event.getAmount(),
                event.getEventTimestamp()
        );

        try {
            log.info("processEvent forwarding to AccountService: eventId={} accountId={}", event.getEventId(), event.getAccountId());
            accountServiceClient.applyTransaction(event.getAccountId(), txRequest);
        } catch (ServiceUnavailableException e) {
            log.error("processEvent AccountService unavailable: eventId={} error={}", event.getEventId(), e.getMessage());
            event.setStatus(EventStatus.FAILED);
            eventRepository.save(event);
            meterRegistry.counter("events.processed", "type", request.getType(), "status", "failed").increment();
            throw e;
        }

        event.setStatus(EventStatus.APPLIED);
        event = eventRepository.save(event);
        log.info("processEvent exit: eventId={} status=APPLIED", event.getEventId());
        meterRegistry.counter("events.processed", "type", request.getType(), "status", "applied").increment();
        return new ProcessEventResult(event, false);
    }

    public Optional<Event> findById(String eventId) {
        log.info("findById entry: eventId={}", eventId);
        Optional<Event> result = eventRepository.findById(eventId);
        log.info("findById exit: eventId={} found={}", eventId, result.isPresent());
        return result;
    }

    public List<Event> findByAccount(String accountId) {
        log.info("findByAccount entry: accountId={}", accountId);
        List<Event> events = eventRepository.findByAccountIdOrderByEventTimestampAsc(accountId);
        log.info("findByAccount exit: accountId={} count={}", accountId, events.size());
        return events;
    }

    private String serializeMetadata(EventRequest request) {
        if (request.getMetadata() == null) return null;
        try {
            return objectMapper.writeValueAsString(request.getMetadata());
        } catch (JsonProcessingException e) {
            return null;
        }
    }
}
