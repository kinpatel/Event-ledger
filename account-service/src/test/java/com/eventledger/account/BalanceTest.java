package com.eventledger.account;

import com.eventledger.account.repository.AccountRepository;
import com.eventledger.account.repository.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class BalanceTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private AccountRepository accountRepository;

    @BeforeEach
    void setUp() {
        transactionRepository.deleteAll();
        accountRepository.deleteAll();
    }

    @Test
    void balanceEqualsSumCreditMinusSumDebit() throws Exception {
        // CREDIT 100 + CREDIT 50 - DEBIT 30 = 120
        applyTx("acct-balance", "evt-c1", "CREDIT", "100.00", "2026-05-15T14:00:00Z");
        applyTx("acct-balance", "evt-c2", "CREDIT", "50.00",  "2026-05-15T14:01:00Z");
        applyTx("acct-balance", "evt-d1", "DEBIT",  "30.00",  "2026-05-15T14:02:00Z");

        mockMvc.perform(get("/accounts/acct-balance/balance"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value("acct-balance"))
                .andExpect(jsonPath("$.balance").value(120.00));
    }

    @Test
    void balanceCorrectRegardlessOfArrivalOrder() throws Exception {
        // Submit in reverse timestamp order — balance must still be correct
        applyTx("acct-order-balance", "evt-r3", "DEBIT",  "25.00",  "2026-05-15T14:02:00Z");
        applyTx("acct-order-balance", "evt-r1", "CREDIT", "200.00", "2026-05-15T14:00:00Z");
        applyTx("acct-order-balance", "evt-r2", "CREDIT", "75.00",  "2026-05-15T14:01:00Z");

        // 200 + 75 - 25 = 250
        mockMvc.perform(get("/accounts/acct-order-balance/balance"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(250.00));
    }

    @Test
    void unknownAccountReturns404() throws Exception {
        mockMvc.perform(get("/accounts/acct-unknown/balance"))
                .andExpect(status().isNotFound());
    }

    private void applyTx(String accountId, String eventId, String type, String amount, String timestamp) throws Exception {
        String payload = String.format("""
                {"eventId":"%s","type":"%s","amount":%s,"eventTimestamp":"%s"}
                """, eventId, type, amount, timestamp);
        mockMvc.perform(post("/accounts/{accountId}/transactions", accountId)
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().is2xxSuccessful());
    }
}
