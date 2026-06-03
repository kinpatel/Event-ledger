package com.eventledger.gateway.service;

import com.eventledger.gateway.model.*;
import com.eventledger.gateway.repository.EventRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class EventService {

    private final EventRepository eventRepository;
    private final AccountServiceClient accountServiceClient;
    private final ObjectMapper objectMapper;

    public EventService(EventRepository eventRepository,
                        AccountServiceClient accountServiceClient,
                        ObjectMapper objectMapper) {
        this.eventRepository = eventRepository;
        this.accountServiceClient = accountServiceClient;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public ProcessEventResult processEvent(EventRequest request) {
        Optional<Event> existing = eventRepository.findById(request.getEventId());
        if (existing.isPresent()) {
            return new ProcessEventResult(existing.get(), true);
        }

        Event event = new Event();
        event.setEventId(request.getEventId());
        event.setAccountId(request.getAccountId());
        event.setType(EventType.valueOf(request.getType()));
        event.setAmount(request.getAmount());
        event.setCurrency(request.getCurrency());
        event.setEventTimestamp(request.getEventTimestamp());
        event.setMetadata(serializeMetadata(request));
        event.setReceivedAt(Instant.now());
        event.setStatus(EventStatus.PENDING);
        event = eventRepository.save(event);

        TransactionRequest txRequest = new TransactionRequest(
                event.getEventId(),
                event.getType().name(),
                event.getAmount(),
                event.getEventTimestamp()
        );
        accountServiceClient.applyTransaction(event.getAccountId(), txRequest);

        event.setStatus(EventStatus.APPLIED);
        event = eventRepository.save(event);
        return new ProcessEventResult(event, false);
    }

    public Optional<Event> findById(String eventId) {
        return eventRepository.findById(eventId);
    }

    public List<Event> findByAccount(String accountId) {
        return eventRepository.findByAccountIdOrderByEventTimestampAsc(accountId);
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
