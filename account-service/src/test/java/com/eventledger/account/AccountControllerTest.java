package com.eventledger.account;

import com.eventledger.account.controller.AccountController;
import com.eventledger.account.exception.AccountNotFoundException;
import com.eventledger.account.service.AccountService;
import com.eventledger.account.service.ApplyResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AccountController.class)
class AccountControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private AccountService accountService;

    private static final String TX_PAYLOAD = """
            {"eventId":"evt-001","type":"CREDIT","amount":100.00,"eventTimestamp":"2026-05-15T14:00:00Z"}
            """;

    @Test
    void applyNewTransactionReturns201() throws Exception {
        when(accountService.applyTransaction(eq("acct-123"), any()))
                .thenReturn(new ApplyResult("applied", false));

        mockMvc.perform(post("/accounts/acct-123/transactions")
                        .contentType(MediaType.APPLICATION_JSON).content(TX_PAYLOAD))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("applied"));
    }

    @Test
    void applyDuplicateTransactionReturns200() throws Exception {
        when(accountService.applyTransaction(eq("acct-123"), any()))
                .thenReturn(new ApplyResult("already_applied", true));

        mockMvc.perform(post("/accounts/acct-123/transactions")
                        .contentType(MediaType.APPLICATION_JSON).content(TX_PAYLOAD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("already_applied"));
    }

    @Test
    void getBalanceReturns200WithComputedValue() throws Exception {
        when(accountService.getBalance("acct-123")).thenReturn(new BigDecimal("250.00"));

        mockMvc.perform(get("/accounts/acct-123/balance"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value("acct-123"))
                .andExpect(jsonPath("$.balance").value(250.00));
    }

    @Test
    void getBalanceReturns404ForUnknownAccount() throws Exception {
        when(accountService.getBalance("acct-unknown"))
                .thenThrow(new AccountNotFoundException("acct-unknown"));

        mockMvc.perform(get("/accounts/acct-unknown/balance"))
                .andExpect(status().isNotFound());
    }
}
