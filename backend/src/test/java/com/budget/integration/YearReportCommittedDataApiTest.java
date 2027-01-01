package com.budget.integration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Fixture E with every request committed and no surrounding test transaction, as in the running app.
 * Uses its own database so the committed rows cannot reach other tests.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:year-report-committed;MODE=PostgreSQL;"
        + "DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;DEFAULT_NULL_ORDERING=HIGH;"
        + "NON_KEYWORDS=YEAR,MONTH,VALUE")
class YearReportCommittedDataApiTest extends YearReportTestSupport {

    @Test
    void ac45_fixtureE_overCommittedData() throws Exception {
        fixtureE();

        JsonNode r = report(2024);

        money(r, "totalSaved", "10000");
        money(r, "netWorth.savings.start", "40000");
        money(r, "netWorth.savings.end", "45300");
        money(r, "emergencyFund.monthsCovered", "0.3");
    }
}
