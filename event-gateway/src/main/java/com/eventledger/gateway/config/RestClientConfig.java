package com.eventledger.gateway.config;

import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import java.util.UUID;

@Configuration
public class RestClientConfig {

    @Value("${account.service.url}")
    private String accountServiceUrl;

    @Bean
    public RestClient restClient(RestClient.Builder builder) {
        return builder
                .baseUrl(accountServiceUrl)
                .requestInterceptor((request, body, execution) -> {
                    String traceId = MDC.get("traceId");
                    if (traceId == null || traceId.isBlank()) {
                        traceId = UUID.randomUUID().toString().replace("-", "");
                    }
                    request.getHeaders().set("X-Trace-Id", traceId);
                    return execution.execute(request, body);
                })
                .build();
    }
}
