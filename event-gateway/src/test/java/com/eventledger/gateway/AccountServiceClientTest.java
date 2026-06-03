package com.eventledger.gateway;

import com.eventledger.gateway.exception.ServiceUnavailableException;
import com.eventledger.gateway.model.TransactionRequest;
import com.eventledger.gateway.service.AccountServiceClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountServiceClientTest {

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private RestClient restClient;

    @InjectMocks
    private AccountServiceClient accountServiceClient;

    @Test
    void successfulCallCompletesWithoutException() {
        // RETURNS_DEEP_STUBS ensures no NPE anywhere in the chain
        assertDoesNotThrow(() ->
                accountServiceClient.applyTransaction("acct-123", sampleRequest()));
    }

    @Test
    void restClientExceptionIsConvertedToServiceUnavailableException() {
        when(restClient.post()).thenThrow(new RestClientException("connection refused"));

        ServiceUnavailableException ex = assertThrows(ServiceUnavailableException.class,
                () -> accountServiceClient.applyTransaction("acct-123", sampleRequest()));

        assertThat(ex.getMessage()).contains("unavailable");
    }

    private TransactionRequest sampleRequest() {
        return new TransactionRequest("evt-001", "CREDIT",
                new BigDecimal("100.00"), Instant.parse("2026-05-15T14:00:00Z"));
    }
}
