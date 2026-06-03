package com.eventledger.account.controller;

import com.eventledger.account.model.TransactionRequest;
import com.eventledger.account.service.AccountDetails;
import com.eventledger.account.service.AccountService;
import com.eventledger.account.service.ApplyResult;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @PostMapping("/accounts/{accountId}/transactions")
    public ResponseEntity<Map<String, Object>> applyTransaction(
            @PathVariable String accountId,
            @Valid @RequestBody TransactionRequest request) {
        ApplyResult result = accountService.applyTransaction(accountId, request);
        HttpStatus status = result.isDuplicate() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(Map.of(
                "accountId", accountId,
                "eventId", request.eventId(),
                "status", result.status()
        ));
    }

    @GetMapping("/accounts/{accountId}/balance")
    public ResponseEntity<Map<String, Object>> getBalance(@PathVariable String accountId) {
        return ResponseEntity.ok(Map.of(
                "accountId", accountId,
                "balance", accountService.getBalance(accountId)
        ));
    }

    @GetMapping("/accounts/{accountId}")
    public ResponseEntity<Map<String, Object>> getAccount(@PathVariable String accountId) {
        AccountDetails details = accountService.getAccountDetails(accountId);
        return ResponseEntity.ok(Map.of(
                "accountId", details.account().getAccountId(),
                "createdAt", details.account().getCreatedAt(),
                "balance", details.balance(),
                "transactions", details.transactions()
        ));
    }
}
