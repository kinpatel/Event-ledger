package com.eventledger.account.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "accounts")
public class Account {

    @Id
    private String accountId;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected Account() {}

    public Account(String accountId) {
        this.accountId = accountId;
        this.createdAt = Instant.now();
    }

    public String getAccountId() { return accountId; }
    public Instant getCreatedAt() { return createdAt; }
}
