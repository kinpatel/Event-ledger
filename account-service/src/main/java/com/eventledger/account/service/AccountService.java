package com.eventledger.account.service;

import com.eventledger.account.exception.AccountNotFoundException;
import com.eventledger.account.model.*;
import com.eventledger.account.repository.AccountRepository;
import com.eventledger.account.repository.TransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
public class AccountService {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);

    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;

    public AccountService(AccountRepository accountRepository, TransactionRepository transactionRepository) {
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
    }

    @Transactional
    public ApplyResult applyTransaction(String accountId, TransactionRequest request) {
        log.info("applyTransaction entry: accountId={} eventId={} type={} amount={}",
                accountId, request.eventId(), request.type(), request.amount());

        if (transactionRepository.existsByEventId(request.eventId())) {
            log.info("applyTransaction duplicate detected: eventId={} accountId={}", request.eventId(), accountId);
            return new ApplyResult("already_applied", true);
        }

        accountRepository.findById(accountId)
                .orElseGet(() -> {
                    log.info("applyTransaction creating new account: accountId={}", accountId);
                    return accountRepository.save(new Account(accountId));
                });

        Transaction tx = new Transaction();
        tx.setAccountId(accountId);
        tx.setEventId(request.eventId());
        tx.setType(TransactionType.valueOf(request.type()));
        tx.setAmount(request.amount());
        tx.setEventTimestamp(request.eventTimestamp());
        transactionRepository.save(tx);

        log.info("applyTransaction exit: accountId={} eventId={} status=applied", accountId, request.eventId());
        return new ApplyResult("applied", false);
    }

    public BigDecimal getBalance(String accountId) {
        log.info("getBalance entry: accountId={}", accountId);
        if (!accountRepository.existsById(accountId)) {
            log.warn("getBalance not found: accountId={}", accountId);
            throw new AccountNotFoundException(accountId);
        }
        BigDecimal balance = transactionRepository.computeBalance(accountId);
        log.info("getBalance exit: accountId={} balance={}", accountId, balance);
        return balance;
    }

    public AccountDetails getAccountDetails(String accountId) {
        log.info("getAccountDetails entry: accountId={}", accountId);
        Account account = accountRepository.findById(accountId)
                .orElseThrow(() -> {
                    log.warn("getAccountDetails not found: accountId={}", accountId);
                    return new AccountNotFoundException(accountId);
                });
        List<Transaction> transactions = transactionRepository.findByAccountIdOrderByEventTimestampAsc(accountId);
        BigDecimal balance = transactionRepository.computeBalance(accountId);
        log.info("getAccountDetails exit: accountId={} txCount={} balance={}", accountId, transactions.size(), balance);
        return new AccountDetails(account, transactions, balance);
    }
}
