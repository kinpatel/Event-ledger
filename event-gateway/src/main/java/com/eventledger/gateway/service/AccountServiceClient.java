package com.eventledger.gateway.service;

import com.eventledger.gateway.exception.ServiceUnavailableException;
import com.eventledger.gateway.model.TransactionRequest;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Service
public class AccountServiceClient {

    private final RestClient restClient;

    public AccountServiceClient(RestClient restClient) {
        this.restClient = restClient;
    }

    public void applyTransaction(String accountId, TransactionRequest request) {
        try {
            restClient.post()
                    .uri("/accounts/{accountId}/transactions", accountId)
                    .body(request)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw new ServiceUnavailableException("account service unavailable, please retry later");
        }
    }
}
