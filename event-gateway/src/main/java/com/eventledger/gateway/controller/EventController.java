package com.eventledger.gateway.controller;

import com.eventledger.gateway.model.Event;
import com.eventledger.gateway.model.EventRequest;
import com.eventledger.gateway.service.EventService;
import com.eventledger.gateway.service.ProcessEventResult;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
public class EventController {

    private final EventService eventService;

    public EventController(EventService eventService) {
        this.eventService = eventService;
    }

    @PostMapping("/events")
    public ResponseEntity<Event> submitEvent(@Valid @RequestBody EventRequest request) {
        ProcessEventResult result = eventService.processEvent(request);
        HttpStatus status = result.isDuplicate() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(result.event());
    }

    @GetMapping("/events/{id}")
    public ResponseEntity<Event> getEvent(@PathVariable String id) {
        return eventService.findById(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/events")
    public ResponseEntity<List<Event>> listEvents(@RequestParam(required = false) String account) {
        if (account == null || account.isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(eventService.findByAccount(account));
    }
}
