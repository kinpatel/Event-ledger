package com.eventledger.gateway.controller;

import com.eventledger.gateway.model.Event;
import com.eventledger.gateway.model.EventRequest;
import com.eventledger.gateway.service.EventService;
import com.eventledger.gateway.service.ProcessEventResult;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
public class EventController {

    private static final Logger log = LoggerFactory.getLogger(EventController.class);

    private final EventService eventService;

    public EventController(EventService eventService) {
        this.eventService = eventService;
    }

    @PostMapping("/events")
    public ResponseEntity<Event> submitEvent(@Valid @RequestBody EventRequest request) {
        log.info("POST /events entry: eventId={} accountId={} type={}", request.getEventId(), request.getAccountId(), request.getType());
        ProcessEventResult result = eventService.processEvent(request);
        HttpStatus status = result.isDuplicate() ? HttpStatus.OK : HttpStatus.CREATED;
        log.info("POST /events exit: eventId={} status={}", request.getEventId(), status.value());
        return ResponseEntity.status(status).body(result.event());
    }

    @GetMapping("/events/{id}")
    public ResponseEntity<Event> getEvent(@PathVariable String id) {
        log.info("GET /events/{} entry", id);
        ResponseEntity<Event> response = eventService.findById(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
        log.info("GET /events/{} exit: status={}", id, response.getStatusCode().value());
        return response;
    }

    @GetMapping("/events")
    public ResponseEntity<List<Event>> listEvents(@RequestParam(required = false) String account) {
        log.info("GET /events entry: account={}", account);
        if (account == null || account.isBlank()) {
            log.warn("GET /events missing required 'account' parameter");
            return ResponseEntity.badRequest().build();
        }
        List<Event> events = eventService.findByAccount(account);
        log.info("GET /events exit: account={} count={}", account, events.size());
        return ResponseEntity.ok(events);
    }
}
