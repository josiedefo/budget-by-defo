package com.budget.integration;

import com.budget.repository.TransactionRepository;
import com.budget.usage.UsageRecorder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** AC-7: a broken recorder must not break the user's change. */
@SpringBootTest(properties = {
        "budget.auth.local-mode=false",
        "BUDGET_AUTH_GOOGLE_CLIENT_ID=dummy-client-id",
        "BUDGET_AUTH_GOOGLE_CLIENT_SECRET=dummy-client-secret",
        "BUDGET_AUTH_ALLOWED_EMAILS=alex@example.com",
        "spring.datasource.url=jdbc:h2:mem:usage-failure;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DEFAULT_NULL_ORDERING=HIGH;NON_KEYWORDS=YEAR,MONTH,VALUE;"
                + "DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class UsageRecorderFailureApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TransactionRepository transactions;

    @MockitoBean
    private UsageRecorder recorder;

    @Test
    void ac7_recorderThrowingStillReturns200AndSaves() throws Exception {
        doThrow(new IllegalStateException("log is broken")).when(recorder).record(any());
        long before = transactions.count();

        int status = mvc.perform(post("/api/transactions")
                        .with(oidcLogin().idToken(t -> t.claim("email", "alex@example.com")))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"EXPENSE\",\"transactionDate\":\"2040-01-05\",\"merchant\":\"Shop\","
                                + "\"amount\":1.00}"))
                .andReturn().getResponse().getStatus();

        verify(recorder).record(any());
        assertThat(status).isEqualTo(200);
        assertThat(transactions.count()).isEqualTo(before + 1);
    }
}
