package com.eventledger.account.service;

import com.eventledger.account.model.Account;
import com.eventledger.account.model.Transaction;

import java.math.BigDecimal;
import java.util.List;

public record AccountDetails(Account account, List<Transaction> transactions, BigDecimal balance) {}
