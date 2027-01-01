package com.budget.integration;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

/** The spec's "one new query for all fund events with their fund. No query per fund". */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class SavingsGoalsQueryCountApiTest extends YearReportTestSupport {

    @Autowired private EntityManagerFactory entityManagerFactory;

    private long statementsForTheReport(int goals) throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        flush();
        // switched on here, so this test needs no Spring context of its own
        boolean enabled = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);
        try {
            statistics.clear();
            assertThat(report(2024).get("savingsGoals").get("goals").size()).isEqualTo(goals);
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(enabled);
        }
    }

    @Test
    void theNumberOfQueriesDoesNotGrowWithTheNumberOfFunds() throws Exception {
        account("Bank", "10000.00", "2020-01-01");
        fundDeposit(fund("Fund 0", null), "1.00", "2024-02-02");
        fundDeposit(fund("Fund 1", null), "1.00", "2024-02-02");
        long withTwo = statementsForTheReport(2);
        assertThat(withTwo).as("statistics are on").isPositive();

        for (int i = 2; i < 14; i++) {
            long id = fund("Fund " + i, null);
            fundDeposit(id, "5.00", "2024-02-02");
            fundWithdrawal(id, "1.00", "2024-03-02");
        }

        assertThat(statementsForTheReport(14)).isEqualTo(withTwo);
    }
}
