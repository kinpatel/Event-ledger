package com.eventledger.gateway;

import com.eventledger.gateway.exception.ServiceUnavailableException;
import com.eventledger.gateway.model.TransactionRequest;
import com.eventledger.gateway.service.AccountServiceClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AccountServiceClientFallbackTest {

    private AccountServiceClient client;

    @BeforeEach
    void setUp() {
        RestClient restClient = mock(RestClient.class, Answers.RETURNS_DEEP_STUBS);
        client = new AccountServiceClient(restClient);
    }

    @Test
    void fallbackMethodThrowsServiceUnavailableExceptionWithExpectedMessage() throws Exception {
        Method fallback = AccountServiceClient.class.getDeclaredMethod(
                "applyTransactionFallback", String.class, TransactionRequest.class, Throwable.class);
        fallback.setAccessible(true);

        try {
            fallback.invoke(client, "acct-123", sampleRequest(), new RuntimeException("circuit open"));
        } catch (InvocationTargetException e) {
            assertThat(e.getCause())
                    .isInstanceOf(ServiceUnavailableException.class)
                    .hasMessageContaining("unavailable");
            return;
        }
        throw new AssertionError("Expected ServiceUnavailableException was not thrown");
    }

    @Test
    void httpServerErrorExceptionTriggersServiceUnavailable() {
        RestClient restClient = mock(RestClient.class, Answers.RETURNS_DEEP_STUBS);
        when(restClient.post()).thenThrow(new HttpServerErrorException(HttpStatus.INTERNAL_SERVER_ERROR));
        AccountServiceClient clientWithError = new AccountServiceClient(restClient);

        assertThrows(ServiceUnavailableException.class,
                () -> clientWithError.applyTransaction("acct-123", sampleRequest()));
    }

    @Test
    void resourceAccessExceptionTriggersServiceUnavailable() {
        RestClient restClient = mock(RestClient.class, Answers.RETURNS_DEEP_STUBS);
        when(restClient.post()).thenThrow(new ResourceAccessException("Connection refused"));
        AccountServiceClient clientWithError = new AccountServiceClient(restClient);

        assertThrows(ServiceUnavailableException.class,
                () -> clientWithError.applyTransaction("acct-123", sampleRequest()));
    }

    private TransactionRequest sampleRequest() {
        return new TransactionRequest("evt-001", "CREDIT",
                new BigDecimal("100.00"), Instant.parse("2026-05-15T14:00:00Z"));
    }
}
