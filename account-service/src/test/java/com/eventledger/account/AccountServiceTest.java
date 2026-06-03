package com.eventledger.account;

import com.eventledger.account.exception.AccountNotFoundException;
import com.eventledger.account.model.Account;
import com.eventledger.account.model.TransactionRequest;
import com.eventledger.account.model.TransactionType;
import com.eventledger.account.repository.AccountRepository;
import com.eventledger.account.repository.TransactionRepository;
import com.eventledger.account.service.AccountService;
import com.eventledger.account.service.ApplyResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccountServiceTest {

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private TransactionRepository transactionRepository;

    @InjectMocks
    private AccountService accountService;

    @Test
    void duplicateTransactionReturnsAlreadyApplied() {
        when(transactionRepository.existsByEventId("evt-dup")).thenReturn(true);

        ApplyResult result = accountService.applyTransaction("acct-123", buildRequest("evt-dup"));

        assertThat(result.status()).isEqualTo("already_applied");
        assertThat(result.isDuplicate()).isTrue();
        verify(transactionRepository, never()).save(any());
    }

    @Test
    void newTransactionIsSavedAndReturnsApplied() {
        when(transactionRepository.existsByEventId("evt-new")).thenReturn(false);
        when(accountRepository.findById("acct-123")).thenReturn(Optional.of(new Account("acct-123")));
        when(transactionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        ApplyResult result = accountService.applyTransaction("acct-123", buildRequest("evt-new"));

        assertThat(result.status()).isEqualTo("applied");
        assertThat(result.isDuplicate()).isFalse();
        verify(transactionRepository).save(any());
    }

    @Test
    void getBalanceThrowsForUnknownAccount() {
        when(accountRepository.existsById("acct-unknown")).thenReturn(false);

        assertThrows(AccountNotFoundException.class,
                () -> accountService.getBalance("acct-unknown"));
    }

    @Test
    void getBalanceReturnsComputedValueFromRepository() {
        when(accountRepository.existsById("acct-123")).thenReturn(true);
        when(transactionRepository.computeBalance("acct-123")).thenReturn(new BigDecimal("250.00"));

        BigDecimal balance = accountService.getBalance("acct-123");

        assertThat(balance).isEqualByComparingTo("250.00");
    }

    private TransactionRequest buildRequest(String eventId) {
        return new TransactionRequest(
                eventId,
                TransactionType.CREDIT.name(),
                new BigDecimal("100.00"),
                Instant.parse("2026-05-15T14:00:00Z")
        );
    }
}
