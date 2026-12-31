package com.budget.integration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Savings balance, opening balances, emergency fund and savings rate. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class YearReportBalanceApiTest extends YearReportTestSupport {

    private long openingEventId(long accountId) throws Exception {
        JsonNode events = call(get("/api/savings/accounts/" + accountId + "/events"), null);
        JsonNode opening = row(events, "note", "Initial balance");
        assertThat(opening).isNotNull();
        return opening.get("id").asLong();
    }

    private long onlineSavings() throws Exception {
        return account("Online savings", "5000.00", "2024-03-01");
    }

    @Test
    void ac49_backDatedAndEditedEvents() throws Exception {
        FixtureE e = fixtureE();
        accountDeposit(e.account(), "500.00", "2025-02-01");
        long thousand = accountDeposit(e.account(), "1000.00", "2024-06-01");

        JsonNode r = report(2024);
        money(r, "savingsBalance.end", "46300");
        money(r, "savingsBalance.start", "40000");

        call(put("/api/savings/accounts/events/" + thousand), "{\"amount\":600.00,\"eventDate\":\"2024-06-01\"}");
        JsonNode edited = report(2024);
        money(edited, "savingsBalance.end", "45900");
        money(edited, "savingsBalance.start", "40000");

        call(delete("/api/savings/accounts/events/" + thousand), null);
        JsonNode deleted = report(2024);
        money(deleted, "savingsBalance.end", "45300");
        money(deleted, "savingsBalance.change", "5300");
    }

    @Test
    void ac50_accountAddedMidYearCountsFromJanuary() throws Exception {
        fixtureE();
        onlineSavings();

        JsonNode r = report(2024);

        money(r, "savingsBalance.start", "45000");
        money(r, "savingsBalance.end", "50300");
        money(r, "savingsBalance.change", "5300");
        JsonNode opening = row(r.get("savingsBalance").get("assumedOpenings"), "accountName", "Online savings");
        assertThat(opening).isNotNull();
        assertThat(opening.get("openedOn").asString()).isEqualTo("2024-03-01");
        money(opening, "amount", "5000");
        // The first account was added on Dec 31, 2023, so it is not assumed for 2024
        assertThat(at(r, "savingsBalance.assumedOpenings").size()).isEqualTo(1);
    }

    @Test
    void ac60_continuityBetweenYears() throws Exception {
        fixtureE();
        onlineSavings();

        JsonNode y2023 = report(2023);
        money(y2023, "savingsBalance.start", "45000");
        money(y2023, "savingsBalance.end", "45000");
        money(y2023, "savingsBalance.change", "0");
        assertThat(at(y2023, "savingsBalance.assumedOpenings").size()).isEqualTo(2);
        assertThat(at(y2023, "savingsBalance.assumedOpenings.0.accountName").asString()).isEqualTo("Main savings");
        assertThat(at(y2023, "savingsBalance.assumedOpenings.1.accountName").asString()).isEqualTo("Online savings");

        money(report(2025), "savingsBalance.start", "50300");
        isNull(report(2022), "savingsBalance");
    }

    @Test
    void ac59_openingBalanceIsNeverPartOfAChange() throws Exception {
        long account = account("Only", "15000.00", "2024-03-01");
        accountDeposit(account, "1000.00", "2024-06-10");
        JsonNode r = report(2024);
        money(r, "savingsBalance.start", "15000");
        money(r, "savingsBalance.end", "16000");
        money(r, "savingsBalance.change", "1000");
    }

    @Test
    void ac61_linkedTransactionBeforeTheAccountWasAdded() throws Exception {
        long account = account("Only", "5000.00", "2024-03-01");
        linkAccount(expense("2024-02-01", "Misc/Transfer", "500.00"), account, "DEPOSIT");
        JsonNode r = report(2024);
        money(r, "savingsBalance.start", "5000");
        money(r, "savingsBalance.end", "5500");
        money(r, "savingsBalance.change", "500");
        money(r, "savingsBalance.linkedChange", "500");
        money(r, "savingsBalance.otherChange", "0");
    }

    @Test
    void ac62_accountAddedWithZeroHasNoOpeningNote() throws Exception {
        long account = account("Only", "0.00", "2024-01-01");
        accountDeposit(account, "700.00", "2024-05-05");
        JsonNode r = report(2024);
        money(r, "savingsBalance.start", "0");
        money(r, "savingsBalance.change", "700");
        assertThat(at(r, "savingsBalance.assumedOpenings").size()).isZero();
    }

    @Test
    void ac63_editingTheOpeningEntry() throws Exception {
        fixtureE();
        long online = onlineSavings();
        long opening = openingEventId(online);

        call(put("/api/savings/accounts/events/" + opening), "{\"amount\":6000.00,\"eventDate\":\"2024-03-01\"}");
        JsonNode amountChanged = report(2024);
        money(amountChanged, "savingsBalance.start", "46000");
        money(amountChanged, "savingsBalance.end", "51300");
        money(amountChanged, "savingsBalance.change", "5300");

        call(put("/api/savings/accounts/events/" + opening), "{\"amount\":5000.00,\"eventDate\":\"2024-03-01\",\"note\":\"moved over\"}");
        JsonNode noteChanged = report(2024);
        money(noteChanged, "savingsBalance.start", "40000");
        money(noteChanged, "savingsBalance.otherChange", "5300");
        assertThat(at(noteChanged, "savingsBalance.assumedOpenings").size()).isZero();
    }

    @Test
    void ac50_openingAfterTheYearIsStillReported_andEventOnJanuary1IsChange() throws Exception {
        long first = account("Only", "100.00", "2023-06-01");
        accountDeposit(first, "10.00", "2024-01-01");
        accountWithdrawal(first, "4.00", "2024-12-31");
        account("Later", "50.00", "2025-02-02");

        JsonNode r = report(2024);

        money(r, "savingsBalance.start", "150");
        money(r, "savingsBalance.end", "156");
        money(r, "savingsBalance.change", "6");
        assertThat(at(r, "savingsBalance.assumedOpenings").size()).isEqualTo(1);
        assertThat(at(r, "savingsBalance.assumedOpenings.0.accountName").asString()).isEqualTo("Later");
    }

    @Test
    void ac51_currentYearEndsToday_andTomorrowIsLeftOut() throws Exception {
        LocalDate today = LocalDate.now();
        long account = account("Only", "1000.00", today.getYear() + "-01-01");
        accountDeposit(account, "100.00", today.toString());
        accountDeposit(account, "999.00", today.plusDays(1).toString());

        JsonNode r = report(today.getYear());

        assertThat(at(r, "savingsBalance.endDate").asString()).isEqualTo(today.toString());
        money(r, "savingsBalance.end", "1100");
        money(r, "savingsBalance.change", "100");
    }

    @Test
    void ac52_removedAccountIsInNeitherBalance() throws Exception {
        long kept = account("Kept", "100.00", "2023-12-31");
        long gone = account("Gone", "900.00", "2023-12-31");
        accountDeposit(gone, "50.00", "2024-02-02");
        accountDeposit(kept, "1.00", "2024-02-02");
        assertThat(at(report(2024), "savingsBalance.hasRemovedAccounts").asBoolean()).isFalse();

        removeAccount(gone);
        JsonNode r = report(2024);

        money(r, "savingsBalance.start", "100");
        money(r, "savingsBalance.end", "101");
        assertThat(at(r, "savingsBalance.hasRemovedAccounts").asBoolean()).isTrue();

        removeAccount(kept);
        isNull(report(2024), "savingsBalance");
    }

    @Test
    void ac57_futureYearHasNeitherBalanceNorFund() throws Exception {
        account("Only", "1000.00", "2023-12-31");
        long fund = fund("Emergency", null);
        fundDeposit(fund, "400.00", "2023-12-31");

        JsonNode r = report(LocalDate.now().getYear() + 1);

        isNull(r, "savingsBalance");
        isNull(r, "emergencyFund");
    }

    // ---- emergency fund ----

    @Test
    void ac48_averageUsesOnlyMonthsWithTransactions() throws Exception {
        account("Only", "30000.00", "2023-12-31");
        long fund = fund("Emergency", null);
        fundDeposit(fund, "21000.00", "2023-12-31");
        for (int month = 1; month <= 10; month++) {
            expense(String.format("2024-%02d-05", month), "Food/Groceries", "7000.00");
        }
        budget(2024, 11);
        budget(2024, 12);

        JsonNode r = report(2024);

        money(r, "emergencyFund.balance", "21000");
        money(r, "emergencyFund.monthsCovered", "3.0");
        assertThat(at(r, "emergencyFund.monthsAveraged").asInt()).isEqualTo(10);
        money(r, "emergencyFund.averageMonthlyLivingCosts", "7000");
        isNull(r, "emergencyFund.target");
        isNull(r, "emergencyFund.progress");
    }

    @Test
    void ac53_severalFundsAreAddedTogether() throws Exception {
        account("Only", "30000.00", "2023-12-31");
        long a = fund("Emergency", "15000");
        long b = fund("emergency - car", null);
        long other = fund("Holiday", "100");
        fundDeposit(a, "10000.00", "2023-12-31");
        fundDeposit(b, "5000.00", "2023-12-31");
        fundDeposit(other, "100.00", "2023-12-31");

        JsonNode r = report(2024);

        money(r, "emergencyFund.balance", "15000");
        isNull(r, "emergencyFund.target");
        isNull(r, "emergencyFund.progress");
        assertThat(at(r, "emergencyFund.names").size()).isEqualTo(2);
    }

    @Test
    void severalFundsWithTargetsShowTheSummedTarget() throws Exception {
        account("Only", "30000.00", "2023-12-31");
        fundDeposit(fund("Emergency", "15000"), "10000.00", "2023-12-31");
        fundDeposit(fund("Car EMERGENCY", "5000"), "5000.00", "2023-12-31");

        JsonNode r = report(2024);

        money(r, "emergencyFund.target", "20000");
        money(r, "emergencyFund.progress", "0.75");
    }

    @Test
    void ac54_closedFundAndLaterMovesKeepThePastYear() throws Exception {
        FixtureE e = fixtureE();
        fundWithdrawal(e.fund(), "2000.00", "2025-02-01");
        closeFund(e.fund(), "2025-07-01");

        money(report(2024), "emergencyFund.balance", "22000");
        isNull(report(2025), "emergencyFund");
    }

    @Test
    void ac54_reallocationLaterLeavesThePastYear() throws Exception {
        FixtureE e = fixtureE();
        long holiday = fund("Holiday", null);
        fundWithdrawal(e.fund(), "2000.00", "2025-02-01");
        reallocate(e.fund(), holiday, "5000.00");

        money(report(2024), "emergencyFund.balance", "22000");
        money(report(2025), "emergencyFund.balance", "20000");
        // the reallocation is dated today, so the current year has it taken out
        money(report(LocalDate.now().getYear()), "emergencyFund.balance", "15000");

        reallocate(holiday, e.fund(), "1000.00");
        money(report(2024), "emergencyFund.balance", "22000");
        money(report(LocalDate.now().getYear()), "emergencyFund.balance", "16000");
    }

    @Test
    void fundClosedOnTheLastDayIsLeftOut_andAFundWithNothingYetIsLeftOut() throws Exception {
        account("Only", "30000.00", "2023-12-31");
        long closed = fund("Emergency old", null);
        fundDeposit(closed, "100.00", "2024-01-01");
        closeFund(closed, "2024-12-31");
        long later = fund("Emergency new", null);
        fundDeposit(later, "300.00", "2025-03-03");

        isNull(report(2024), "emergencyFund");
        JsonNode y2023 = report(2023);
        isNull(y2023, "emergencyFund");
    }

    @Test
    void ac55_noSavingsRateWithoutIncome_andNoMonthsWithoutLivingCosts() throws Exception {
        account("Only", "30000.00", "2023-12-31");
        fundDeposit(fund("Emergency", null), "100.00", "2023-12-31");
        income("2024-01-05", "Food/Groceries", "25.00");

        JsonNode r = report(2024);

        money(r, "earnedIncome", "0");
        money(r, "livingCosts", "-25");
        isNull(r, "savingsRate");
        isNull(r, "emergencyFund.monthsCovered");
        isNull(r, "emergencyFund.averageMonthlyLivingCosts");
    }

    @Test
    void ac56_currentMonthDoesNotAffectMonthsCovered() throws Exception {
        LocalDate today = LocalDate.now();
        account("Only", "30000.00", today.getYear() + "-01-01");
        fundDeposit(fund("Emergency", null), "3000.00", today.getYear() + "-01-01");
        expense(today.withDayOfMonth(1).toString(), "Food/Groceries", "9999.00");
        boolean hasFinishedMonth = today.getMonthValue() > 1;
        if (hasFinishedMonth) {
            expense(today.withDayOfMonth(1).minusMonths(1).toString(), "Food/Groceries", "1000.00");
        }

        // On the last day of a month the current month is still not over
        JsonNode r = report(today.getYear());

        if (hasFinishedMonth) {
            money(r, "emergencyFund.monthsCovered", "3.0");
            money(r, "emergencyFund.averageMonthlyLivingCosts", "1000");
            assertThat(at(r, "emergencyFund.monthsAveraged").asInt()).isEqualTo(1);
        } else {
            isNull(r, "emergencyFund.monthsCovered");
        }
    }
}
