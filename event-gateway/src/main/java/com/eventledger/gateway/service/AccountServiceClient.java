package com.eventledger.gateway.service;

import com.eventledger.gateway.exception.ServiceUnavailableException;
import com.eventledger.gateway.model.TransactionRequest;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Service
public class AccountServiceClient {

    private static final Logger log = LoggerFactory.getLogger(AccountServiceClient.class);

    private final RestClient restClient;

    public AccountServiceClient(RestClient restClient) {
        this.restClient = restClient;
    }

    @CircuitBreaker(name = "accountService", fallbackMethod = "applyTransactionFallback")
    public void applyTransaction(String accountId, TransactionRequest request) {
        log.info("applyTransaction entry: accountId={} eventId={} type={} amount={}",
                accountId, request.eventId(), request.type(), request.amount());
        try {
            restClient.post()
                    .uri("/accounts/{accountId}/transactions", accountId)
                    .body(request)
                    .retrieve()
                    .toBodilessEntity();
            log.info("applyTransaction exit: accountId={} eventId={} success", accountId, request.eventId());
        } catch (RestClientException e) {
            log.warn("applyTransaction HTTP error: accountId={} eventId={} error={}", accountId, request.eventId(), e.getMessage());
            throw new ServiceUnavailableException("account service unavailable, please retry later");
        }
    }

    private void applyTransactionFallback(String accountId, TransactionRequest request, Throwable t) {
        log.warn("applyTransaction circuit breaker open: accountId={} eventId={} cause={}", accountId, request.eventId(), t.getMessage());
        throw new ServiceUnavailableException("account service unavailable, please retry later");
    }
}
