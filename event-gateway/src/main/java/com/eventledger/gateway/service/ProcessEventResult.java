package com.eventledger.gateway.service;

import com.eventledger.gateway.model.Event;

public record ProcessEventResult(Event event, boolean isDuplicate) {}
