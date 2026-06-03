package com.eventledger.account.service;

import com.eventledger.account.exception.AccountNotFoundException;
import com.eventledger.account.model.*;
import com.eventledger.account.repository.AccountRepository;
import com.eventledger.account.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
public class AccountService {

    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;

    public AccountService(AccountRepository accountRepository, TransactionRepository transactionRepository) {
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
    }

    @Transactional
    public ApplyResult applyTransaction(String accountId, TransactionRequest request) {
        if (transactionRepository.existsByEventId(request.eventId())) {
            return new ApplyResult("already_applied", true);
        }

        accountRepository.findById(accountId)
                .orElseGet(() -> accountRepository.save(new Account(accountId)));

        Transaction tx = new Transaction();
        tx.setAccountId(accountId);
        tx.setEventId(request.eventId());
        tx.setType(TransactionType.valueOf(request.type()));
        tx.setAmount(request.amount());
        tx.setEventTimestamp(request.eventTimestamp());
        transactionRepository.save(tx);

        return new ApplyResult("applied", false);
    }

    public BigDecimal getBalance(String accountId) {
        if (!accountRepository.existsById(accountId)) {
            throw new AccountNotFoundException(accountId);
        }
        return transactionRepository.computeBalance(accountId);
    }

    public AccountDetails getAccountDetails(String accountId) {
        Account account = accountRepository.findById(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
        List<Transaction> transactions = transactionRepository.findByAccountIdOrderByEventTimestampAsc(accountId);
        BigDecimal balance = transactionRepository.computeBalance(accountId);
        return new AccountDetails(account, transactions, balance);
    }
}
