package com.eventledger.gateway.model;

import java.math.BigDecimal;
import java.time.Instant;

public record TransactionRequest(
        String eventId,
        String type,
        BigDecimal amount,
        Instant eventTimestamp
) {}
