package com.eventledger.account.controller;

import com.eventledger.account.model.TransactionRequest;
import com.eventledger.account.service.AccountDetails;
import com.eventledger.account.service.AccountService;
import com.eventledger.account.service.ApplyResult;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
public class AccountController {

    private static final Logger log = LoggerFactory.getLogger(AccountController.class);

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @PostMapping("/accounts/{accountId}/transactions")
    public ResponseEntity<Map<String, Object>> applyTransaction(
            @PathVariable String accountId,
            @Valid @RequestBody TransactionRequest request) {
        log.info("POST /accounts/{}/transactions entry: eventId={} type={}", accountId, request.eventId(), request.type());
        ApplyResult result = accountService.applyTransaction(accountId, request);
        HttpStatus status = result.isDuplicate() ? HttpStatus.OK : HttpStatus.CREATED;
        log.info("POST /accounts/{}/transactions exit: eventId={} status={}", accountId, request.eventId(), status.value());
        return ResponseEntity.status(status).body(Map.of(
                "accountId", accountId,
                "eventId", request.eventId(),
                "status", result.status()
        ));
    }

    @GetMapping("/accounts/{accountId}/balance")
    public ResponseEntity<Map<String, Object>> getBalance(@PathVariable String accountId) {
        log.info("GET /accounts/{}/balance entry", accountId);
        var balance = accountService.getBalance(accountId);
        log.info("GET /accounts/{}/balance exit: balance={}", accountId, balance);
        return ResponseEntity.ok(Map.of(
                "accountId", accountId,
                "balance", balance
        ));
    }

    @GetMapping("/accounts/{accountId}")
    public ResponseEntity<Map<String, Object>> getAccount(@PathVariable String accountId) {
        log.info("GET /accounts/{} entry", accountId);
        AccountDetails details = accountService.getAccountDetails(accountId);
        log.info("GET /accounts/{} exit: txCount={}", accountId, details.transactions().size());
        return ResponseEntity.ok(Map.of(
                "accountId", details.account().getAccountId(),
                "createdAt", details.account().getCreatedAt(),
                "balance", details.balance(),
                "transactions", details.transactions()
        ));
    }
}
