package com.budget.integration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Fixtures E and V, the treatment table, spending, missing transactions and the 400. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class YearReportSavingsApiTest extends YearReportTestSupport {

    // ---- fixtures E and V ----

    @Test
    void ac45_ac3_ac4_fixtureE_totals() throws Exception {
        fixtureE();
        JsonNode r = report(2024);

        assertThat(r.get("hasBudgets").asBoolean()).isTrue();
        money(r, "earnedIncome", "100000");
        money(r, "livingCosts", "88000");
        money(r, "needsLink.amount", "2000");
        money(r, "totalSaved", "10000");
        money(r, "leftOver", "3000");
        money(r, "movedIn", "7000");
        money(r, "takenOut", "0");
        money(r, "savingsRate", "0.1000");
        money(r, "savingsBalance.start", "40000");
        money(r, "savingsBalance.end", "45300");
        money(r, "savingsBalance.change", "5300");
        assertThat(at(r, "savingsBalance.endDate").asString()).isEqualTo("2024-12-31");
        assertThat(at(r, "takenOutItems").size()).isZero();
        money(r, "paidFromSavings.amount", "2000");
        assertThat(at(r, "paidFromSavings.funds").size()).isEqualTo(1);
        isNull(r, "paidFromSavings.funds.0.name");
        assertThat(at(r, "needsLink.transactions").size()).isEqualTo(1);
        assertThat(at(r, "needsLink.transactions.0.itemName").asString()).isEqualTo("Roth IRA");
        assertThat(at(r, "needsLink.transactions.0.reason").asString()).isEqualTo("NO_LINK");
    }

    @Test
    void ac20_fixtureE_whyItDiffers() throws Exception {
        fixtureE();
        JsonNode r = report(2024);
        money(r, "savingsBalance.linkedChange", "5000");
        money(r, "savingsBalance.otherChange", "300");
        money(r, "leftOver", "3000");
    }

    @Test
    void ac47_fixtureE_emergencyFund() throws Exception {
        fixtureE();
        JsonNode r = report(2024);
        assertThat(at(r, "emergencyFund.names.0").asString()).isEqualTo("Emergency fund");
        money(r, "emergencyFund.balance", "22000");
        money(r, "emergencyFund.target", "30000");
        money(r, "emergencyFund.progress", "0.7333");
        assertThat(at(r, "emergencyFund.monthsAveraged").asInt()).isEqualTo(1);
        money(r, "emergencyFund.averageMonthlyLivingCosts", "88000");
        money(r, "emergencyFund.monthsCovered", "0.3");
    }

    @Test
    void ac21_fixtureE_whereItWent() throws Exception {
        fixtureE();
        JsonNode r = report(2024);
        assertThat(at(r, "livingSections").size()).isEqualTo(2);
        assertThat(at(r, "livingSections.0.name").asString()).isEqualTo("Food");
        money(r, "livingSections.0.amount", "86000");
        money(r, "livingSections.0.share", "0.9773");
        assertThat(at(r, "livingSections.1.name").asString()).isEqualTo("Vacation");
        money(r, "livingSections.1.amount", "2000");
        money(r, "livingSections.1.share", "0.0227");
        assertThat(row(r.get("livingSections"), "name", "Savings")).isNull();
        assertThat(at(r, "incomeSections").size()).isEqualTo(1);
        isNull(r, "incomeSections.0.share");
    }

    @Test
    void ac6_linkingRothAsAccountDepositMovesItIn() throws Exception {
        FixtureE e = fixtureE();
        linkAccount(e.roth(), e.account(), "DEPOSIT");
        JsonNode r = report(2024);
        money(r, "movedIn", "9000");
        money(r, "totalSaved", "12000");
        money(r, "livingCosts", "88000");
        money(r, "needsLink.amount", "0");
        assertThat(at(r, "needsLink.transactions").size()).isZero();
    }

    @Test
    void ac7_linkingRothOnlyToAFundChangesNoTotal() throws Exception {
        FixtureE e = fixtureE();
        linkFund(e.roth(), e.fund(), "DEPOSIT_ALLOCATED");
        JsonNode r = report(2024);
        money(r, "earnedIncome", "100000");
        money(r, "livingCosts", "88000");
        money(r, "needsLink.amount", "2000");
        money(r, "totalSaved", "10000");
        money(r, "leftOver", "3000");
        money(r, "movedIn", "7000");
        money(r, "takenOut", "0");
        assertThat(at(r, "needsLink.transactions.0.id").asLong()).isEqualTo(e.roth());
        assertThat(at(r, "needsLink.transactions.0.reason").asString()).isEqualTo("FUND_ONLY");
    }

    @Test
    void ac8_incomeUnderSavingsWithoutALinkIsTakenBack_andLinkingItChangesNothing() throws Exception {
        FixtureE e = fixtureE();
        long back = income("2024-01-10", "Savings/Emergency", "400.00");
        JsonNode before = report(2024);
        money(before, "leftOver", "3400");
        money(before, "takenOut", "400");
        money(before, "totalSaved", "10000");

        linkAccount(back, e.account(), "WITHDRAWAL");
        JsonNode after = report(2024);
        for (String field : new String[] {"leftOver", "takenOut", "totalSaved", "movedIn", "livingCosts",
                "earnedIncome", "needsLink.amount"}) {
            assertThat(dec(after, field)).as(field).isEqualByComparingTo(dec(before, field));
        }
    }

    @Test
    void ac46_ac1_ac2_fixtureV() throws Exception {
        fixtureV();
        JsonNode r = report(2023);
        money(r, "earnedIncome", "100000");
        money(r, "livingCosts", "87800");
        money(r, "totalSaved", "12200");
        money(r, "leftOver", "5200");
        money(r, "movedIn", "9000");
        money(r, "takenOut", "2000");
        money(r, "needsLink.amount", "0");
        money(r, "savingsRate", "0.1220");
        money(r, "savingsBalance.start", "40000");
        money(r, "savingsBalance.end", "47000");
        money(r, "savingsBalance.change", "7000");
        money(r, "savingsBalance.linkedChange", "7000");
        money(r, "savingsBalance.otherChange", "0");
        isNull(r, "emergencyFund");
        money(r, "paidFromSavings.amount", "1800");
        assertThat(at(r, "paidFromSavings.funds").size()).isEqualTo(1);
        assertThat(at(r, "paidFromSavings.funds.0.name").asString()).isEqualTo("Vacation");
        money(r, "paidFromSavings.funds.0.amount", "1800");
        assertThat(row(at(r, "incomeSections.0.items"), "name", "From savings")).isNull();
        assertThat(at(r, "movedInItems.0.inSavingsSection").asBoolean()).isTrue();
        assertThat(at(r, "takenOutItems.0.itemName").asString()).isEqualTo("From savings");
    }

    @Test
    void ac17_refundLowersLivingCostsButNotPaidFromSavings() throws Exception {
        fixtureV();
        income("2023-01-09", "Vacation/Flights", "300.00");
        JsonNode r = report(2023);
        money(r, "livingCosts", "87500");
        money(r, "totalSaved", "12500");
        money(r, "paidFromSavings.amount", "1800");
    }

    @Test
    void ac9_leftOverEqualsTotalActualSavingsOfMonthsView_andInsightIsUnchanged() throws Exception {
        fixtureE();
        income("2024-02-10", "Income/Salary", "1234.56");
        expense("2024-03-11", "Food/Groceries", "99.99");
        JsonNode r = report(2024);
        JsonNode yearly = call(get("/api/budgets/2024"), null);
        assertThat(dec(r, "leftOver")).isEqualByComparingTo(dec(yearly, "totalActualSavings"));

        // Nearby behaviour: the Months view and Insights still report raw actuals, links or not
        money(yearly, "totalActualIncome", "101234.56");
        money(yearly, "totalActualExpenses", "97099.99");
        JsonNode insight = call(get("/api/budgets/2024/item-insight")
                .param("section", "Savings").param("item", "Emergency"), null);
        money(insight, "annualActual", "7000");
    }

    // ---- treatment table, one counted transaction of 100 at a time ----

    @ParameterizedTest(name = "{0}")
    @CsvSource(nullValues = "-", value = {
        // label, type, section/item, account link, fund link, movedIn, takenOut, needsLink, living, earned, paid, possible
        "row1 expense account deposit,           EXPENSE, Misc/X,    DEPOSIT,    -,                 100, 0,   0,   0,    0,   0,   0",
        "row2 expense account withdrawal,        EXPENSE, Misc/X,    WITHDRAWAL, -,                 0,   0,   0,   100,  0,   100, 0",
        "row3 expense fund withdrawal,           EXPENSE, Misc/X,    -,          WITHDRAWAL,        0,   0,   0,   100,  0,   100, 0",
        "row4 expense fund deposit,              EXPENSE, Misc/X,    -,          DEPOSIT_ALLOCATED, 0,   0,   100, 0,    0,   0,   0",
        "row5 expense no link in Savings,        EXPENSE, Savings/X, -,          -,                 0,   0,   100, 0,    0,   0,   0",
        "row6 expense no link elsewhere,         EXPENSE, Misc/X,    -,          -,                 0,   0,   0,   100,  0,   0,   0",
        "row7 income account withdrawal,         INCOME,  Income/X,  WITHDRAWAL, -,                 0,   100, 0,   0,    0,   0,   0",
        "row8 income account deposit,            INCOME,  Income/X,  DEPOSIT,    -,                 0,   0,   0,   0,    100, 0,   0",
        "row9 income no link in Savings,         INCOME,  Savings/X, -,          -,                 0,   100, 0,   0,    0,   0,   0",
        "row10 income fund withdrawal in income, INCOME,  Income/X,  -,          WITHDRAWAL,        0,   0,   0,   0,    100, 0,   100",
        "row11 income elsewhere lowers costs,    INCOME,  Misc/X,    -,          -,                 0,   0,   0,   -100, 0,   0,   0",
        "account link wins deposit over fund W,  EXPENSE, Misc/X,    DEPOSIT,    WITHDRAWAL,        100, 0,   0,   0,    0,   0,   0",
        "account link wins deposit over fund D,  EXPENSE, Misc/X,    DEPOSIT,    DEPOSIT_ALLOCATED, 100, 0,   0,   0,    0,   0,   0",
        "account link wins withdrawal over fundD,EXPENSE, Savings/X, WITHDRAWAL, DEPOSIT_ALLOCATED, 0,   0,   0,   100,  0,   100, 0",
        "account deposit beats row10,            INCOME,  Income/X,  DEPOSIT,    WITHDRAWAL,        0,   0,   0,   0,    100, 0,   0",
        "account withdrawal beats row10,         INCOME,  Income/X,  WITHDRAWAL, WITHDRAWAL,        0,   100, 0,   0,    0,   0,   0",
        "row8 in Savings section stays ordinary, INCOME,  Savings/X, DEPOSIT,    -,                 0,   0,   0,   -100, 0,   0,   0",
        "row9 beats fund withdrawal,             INCOME,  Savings/X, -,          WITHDRAWAL,        0,   100, 0,   0,    0,   0,   0",
        "row9 ignores fund deposit,              INCOME,  Savings/X, -,          DEPOSIT_ALLOCATED, 0,   100, 0,   0,    0,   0,   0",
        "row11 fund withdrawal outside income,   INCOME,  Misc/X,    -,          WITHDRAWAL,        0,   0,   0,   -100, 0,   0,   0",
        "row11 fund deposit in income,           INCOME,  Income/X,  -,          DEPOSIT_ALLOCATED, 0,   0,   0,   0,    100, 0,   0",
        "row5 Savings name ignores case,         EXPENSE, SAVINGS/X, -,          -,                 0,   0,   100, 0,    0,   0,   0",
        "row6 Extra Savings is not the section,  EXPENSE, Extra Savings/X, -,    -,                 0,   0,   0,   100,  0,   0,   0",
    })
    void treatmentTable(String label, String type, String path, String accountLink, String fundLink,
                        String movedIn, String takenOut, String needsLink, String living, String earned,
                        String paid, String possible) throws Exception {
        long account = account("A", "10000.00", "2023-12-31");
        long fund = fund("F", null);
        fundDeposit(fund, "1000.00", "2023-12-31");
        long id = counted(type, "2024-04-10", path, "100.00");
        if (accountLink != null) {
            linkAccount(id, account, accountLink);
        }
        if (fundLink != null) {
            linkFund(id, fund, fundLink);
        }

        JsonNode r = report(2024);

        money(r, "movedIn", movedIn);
        money(r, "takenOut", takenOut);
        money(r, "needsLink.amount", needsLink);
        money(r, "livingCosts", living);
        money(r, "earnedIncome", earned);
        money(r, "paidFromSavings.amount", paid);
        money(r, "possibleTransfers.amount", possible);
        money(r, "missing.count", "0");
        assertThat(dec(r, "leftOver")).isEqualByComparingTo(
                dec(call(get("/api/budgets/2024"), null), "totalActualSavings"));
    }

    @Test
    void savingsSectionNameIsTrimmed_andAnIncomeSectionCalledSavingsIsNotOne() throws Exception {
        long sectionId = section(2024, 1, "  savings ", false);
        long itemId = item(2024, 1, "  savings ", "Pot", false);
        transaction("EXPENSE", "2024-01-05", "trimmed", "40.00", sectionId, itemId);
        long incomeSection = section(2024, 2, "Savings ", true);
        long incomeItem = item(2024, 2, "Savings ", "Interest", true);
        transaction("INCOME", "2024-02-05", "interest", "7.00", incomeSection, incomeItem);

        JsonNode r = report(2024);

        money(r, "needsLink.amount", "40");
        money(r, "takenOut", "0");
        money(r, "earnedIncome", "7");
    }

    @Test
    void ac10_bothDepositLinksCountOnce() throws Exception {
        long account = account("A", "10000.00", "2023-12-31");
        long fund = fund("F", null);
        long id = expense("2024-01-05", "Misc/Transfer", "500.00");
        linkAccount(id, account, "DEPOSIT");
        linkFund(id, fund, "DEPOSIT_ALLOCATED");
        money(report(2024), "movedIn", "500");
    }

    @Test
    void ac11_fundDepositOnlyNeedsAccountLink_andIsAbsentFromItsSection() throws Exception {
        account("A", "10000.00", "2023-12-31");
        long fund = fund("F", null);
        expense("2024-01-05", "Misc/Other", "25.00");
        long id = expense("2024-01-05", "Misc/Transfer", "500.00");
        linkFund(id, fund, "DEPOSIT_ALLOCATED");

        JsonNode r = report(2024);

        assertThat(at(r, "needsLink.transactions.0.id").asLong()).isEqualTo(id);
        money(r, "needsLink.amount", "500");
        money(row(r.get("livingSections"), "name", "Misc"), "amount", "25");
        assertThat(row(row(r.get("livingSections"), "name", "Misc").get("items"), "name", "Transfer")).isNull();
        money(r, "movedIn", "0");
    }

    @Test
    void ac12_accountWithdrawalIncomeLeavesTotalSavedAsIfAbsent() throws Exception {
        long account = account("A", "10000.00", "2023-12-31");
        income("2024-01-05", "Income/Salary", "1000.00");
        expense("2024-01-06", "Food/Groceries", "300.00");
        JsonNode before = report(2024);
        long id = income("2024-01-07", "Income/From savings", "400.00");
        linkAccount(id, account, "WITHDRAWAL");

        JsonNode after = report(2024);

        assertThat(dec(after, "takenOut")).isEqualByComparingTo(dec(before, "takenOut").add(new java.math.BigDecimal("400")));
        assertThat(dec(after, "totalSaved")).isEqualByComparingTo(dec(before, "totalSaved"));
    }

    @Test
    void ac13_accountDepositIncomeRaisesTotalSavedOnce() throws Exception {
        long account = account("A", "10000.00", "2023-12-31");
        income("2024-01-05", "Income/Salary", "1000.00");
        JsonNode before = report(2024);
        long id = income("2024-01-07", "Income/Interest", "50.00");
        linkAccount(id, account, "DEPOSIT");

        JsonNode after = report(2024);

        money(after, "movedIn", "0");
        money(before, "totalSaved", "1000");
        money(after, "totalSaved", "1050");
    }

    @Test
    void ac14_bothWithdrawalLinksCountOnceUnderTheFund() throws Exception {
        long account = account("A", "10000.00", "2023-12-31");
        long fund = fund("Vacation", null);
        fundDeposit(fund, "1000.00", "2023-12-31");
        long id = expense("2024-01-05", "Vacation/Flights", "600.00");
        linkAccount(id, account, "WITHDRAWAL");
        linkFund(id, fund, "WITHDRAWAL");

        JsonNode r = report(2024);

        money(r, "livingCosts", "600");
        money(r, "paidFromSavings.amount", "600");
        assertThat(at(r, "paidFromSavings.funds").size()).isEqualTo(1);
        assertThat(at(r, "paidFromSavings.funds.0.name").asString()).isEqualTo("Vacation");
        money(r, "paidFromSavings.funds.0.amount", "600");
        money(r, "takenOut", "0");
    }

    @Test
    void ac15_accountDepositWithFundWithdrawalIsMovedInNotPaidFromSavings() throws Exception {
        long account = account("A", "10000.00", "2023-12-31");
        long fund = fund("F", null);
        fundDeposit(fund, "1000.00", "2023-12-31");
        long id = expense("2024-01-05", "Misc/Transfer", "300.00");
        linkAccount(id, account, "DEPOSIT");
        linkFund(id, fund, "WITHDRAWAL");

        JsonNode r = report(2024);

        money(r, "movedIn", "300");
        money(r, "paidFromSavings.amount", "0");
        assertThat(at(r, "paidFromSavings.funds").size()).isZero();
    }

    @Test
    void ac16_incomeLinkedOnlyToAFundIsListed() throws Exception {
        account("A", "10000.00", "2023-12-31");
        long fund = fund("F", null);
        fundDeposit(fund, "1000.00", "2023-12-31");
        long id = income("2024-01-05", "Income/Salary", "700.00");
        linkFund(id, fund, "WITHDRAWAL");

        JsonNode r = report(2024);

        money(r, "earnedIncome", "700");
        money(r, "possibleTransfers.amount", "700");
        assertThat(at(r, "possibleTransfers.transactions.0.id").asLong()).isEqualTo(id);
        assertThat(at(r, "possibleTransfers.transactions.0.reason").asString()).isEqualTo("FUND_ONLY");
        assertThat(at(r, "possibleTransfers.transactions.0.type").asString()).isEqualTo("INCOME");
    }

    @Test
    void ac18_excludedAndUncategorisedTransactionsNeverMoveSavings() throws Exception {
        long account = account("A", "10000.00", "2023-12-31");
        long excluded = item(2024, 1, "Misc/Hidden");
        exclude(excluded);
        long a = transaction("EXPENSE", "2024-01-05", "excluded", "300.00", section(2024, 1, "Misc", false), excluded);
        long b = transaction("EXPENSE", "2024-01-06", "none", "300.00", null, null);
        linkAccount(a, account, "DEPOSIT");
        linkAccount(b, account, "DEPOSIT");
        long excludedSaving = item(2024, 1, "Savings/Hidden saving");
        exclude(excludedSaving);
        transaction("EXPENSE", "2024-01-07", "excluded saving", "55.00",
                section(2024, 1, "Savings", false), excludedSaving);

        JsonNode r = report(2024);

        money(r, "movedIn", "0");
        money(r, "needsLink.amount", "0");
        money(r, "livingCosts", "0");
        money(r, "totalSaved", "0");
        assertThat(at(r, "movedInItems").size()).isZero();
    }

    @Test
    void ac19_movedInOutsideSavingsSectionIsFlagged() throws Exception {
        long account = account("A", "10000.00", "2023-12-31");
        long id = expense("2024-01-05", "Misc/Transfer", "250.00");
        linkAccount(id, account, "DEPOSIT");

        JsonNode r = report(2024);

        assertThat(at(r, "movedInItems.0.sectionName").asString()).isEqualTo("Misc");
        assertThat(at(r, "movedInItems.0.itemName").asString()).isEqualTo("Transfer");
        money(r, "movedInItems.0.amount", "250");
        assertThat(at(r, "movedInItems.0.inSavingsSection").asBoolean()).isFalse();
        assertThat(row(r.get("livingSections"), "name", "Misc")).isNull();
    }

    @Test
    void paidFromSavings_fundsAreLargestFirstAndUnknownLast() throws Exception {
        long account = account("A", "10000.00", "2023-12-31");
        long small = fund("Small", null);
        long big = fund("Big", null);
        fundDeposit(small, "1000.00", "2023-12-31");
        fundDeposit(big, "1000.00", "2023-12-31");
        linkFund(expense("2024-01-05", "Misc/a", "100.00"), small, "WITHDRAWAL");
        linkFund(expense("2024-01-05", "Misc/b", "200.00"), big, "WITHDRAWAL");
        linkAccount(expense("2024-01-05", "Misc/c", "900.00"), account, "WITHDRAWAL");

        JsonNode r = report(2024);

        money(r, "paidFromSavings.amount", "1200");
        assertThat(at(r, "paidFromSavings.funds.0.name").asString()).isEqualTo("Big");
        assertThat(at(r, "paidFromSavings.funds.1.name").asString()).isEqualTo("Small");
        isNull(r, "paidFromSavings.funds.2.name");
        money(r, "paidFromSavings.funds.2.amount", "900");
    }

    @Test
    void linkedTransactionThatIsEditedOrDeletedIsFollowed() throws Exception {
        FixtureE e = fixtureE();
        call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/transactions/" + e.transfer()),
                "{\"amount\":7500.00}");
        JsonNode edited = report(2024);
        money(edited, "movedIn", "7500");
        money(edited, "savingsBalance.end", "45800");
        money(edited, "savingsBalance.linkedChange", "5500");

        call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/transactions/" + e.transfer()),
                null);
        JsonNode deleted = report(2024);
        money(deleted, "movedIn", "0");
        money(deleted, "savingsBalance.end", "38300");
        money(deleted, "savingsBalance.start", "40000");
    }

    // ---- where it went ----

    @Test
    void ac22_namesMatchIgnoringCaseAcrossMonths_latestMonthNames() throws Exception {
        expense("2024-01-05", "Food/Groceries", "10.00");
        expense("2024-02-05", "food/GROCERIES", "15.00");

        JsonNode r = report(2024);

        assertThat(at(r, "livingSections").size()).isEqualTo(1);
        assertThat(at(r, "livingSections.0.name").asString()).isEqualTo("food");
        assertThat(at(r, "livingSections.0.items").size()).isEqualTo(1);
        assertThat(at(r, "livingSections.0.items.0.name").asString()).isEqualTo("GROCERIES");
        money(r, "livingSections.0.items.0.amount", "25");
    }

    @Test
    void ac24_nonPositiveLivingCostsGiveNoShares_andRefundsSortLast() throws Exception {
        income("2024-01-05", "Food/Groceries", "50.00");
        JsonNode r = report(2024);
        money(r, "livingCosts", "-50");
        isNull(r, "livingSections.0.share");
        isNull(r, "livingSections.0.items.0.share");

        expense("2024-01-06", "Home/Rent", "200.00");
        expense("2024-01-06", "Auto/Fuel", "200.00");
        JsonNode mixed = report(2024);
        money(mixed, "livingCosts", "350");
        // equal amounts sort by name, the negative one comes last
        assertThat(at(mixed, "livingSections.0.name").asString()).isEqualTo("Auto");
        assertThat(at(mixed, "livingSections.1.name").asString()).isEqualTo("Home");
        assertThat(at(mixed, "livingSections.2.name").asString()).isEqualTo("Food");
        money(mixed, "livingSections.0.share", "0.5714");
        money(mixed, "livingSections.2.share", "-0.1429");
    }

    // ---- missing transactions ----

    private void threeMissing() throws Exception {
        transaction("EXPENSE", "2024-05-01", "no category", "80.00", null, null);
        transaction("INCOME", "2024-04-01", "no item", "30.00", section(2024, 4, "Food", false), null);
        transaction("EXPENSE", "2024-03-04", "wrong month", "45.00",
                section(2024, 2, "Food", false), item(2024, 2, "Food/Groceries"));
    }

    @Test
    void ac35_ac36_missingTransactions() throws Exception {
        threeMissing();

        JsonNode r = report(2024);

        money(r, "missing.count", "3");
        money(r, "missing.moneyOut", "125");
        money(r, "missing.moneyIn", "30");
        money(r, "missing.noCategoryCount", "1");
        assertThat(at(r, "missing.transactions").size()).isEqualTo(2);
        // newest first
        assertThat(at(r, "missing.transactions.0.merchant").asString()).isEqualTo("no item");
        assertThat(at(r, "missing.transactions.0.reason").asString()).isEqualTo("NO_ITEM");
        assertThat(at(r, "missing.transactions.0.sectionName").asString()).isEqualTo("Food");
        isNull(r, "missing.transactions.0.itemName");
        assertThat(at(r, "missing.transactions.1.reason").asString()).isEqualTo("WRONG_MONTH");
        assertThat(at(r, "missing.transactions.1.itemName").asString()).isEqualTo("Groceries");
        assertThat(at(r, "missing.transactions.1.date").asString()).isEqualTo("2024-03-04");
        money(r, "totalSaved", "0");
    }

    @Test
    void ac36_transactionsPageFilterReturnsTheNoCategoryOne() throws Exception {
        threeMissing();
        JsonNode page = call(get("/api/transactions").param("uncategorized", "true")
                .param("startDate", "2024-01-01").param("endDate", "2024-12-31"), null);
        assertThat(page.get("content").size()).isEqualTo(1);
        assertThat(at(page, "content.0.merchant").asString()).isEqualTo("no category");
    }

    @Test
    void ac37_excludedItemsAndCountedTransactionsAreNeverMissing() throws Exception {
        long excluded = item(2024, 1, "Misc/Hidden");
        exclude(excluded);
        long sectionId = section(2024, 1, "Misc", false);
        transaction("EXPENSE", "2024-01-05", "excluded", "10.00", sectionId, excluded);
        transaction("EXPENSE", "2024-06-05", "excluded, wrong month", "10.00", sectionId, excluded);
        expense("2024-01-05", "Misc/Shown", "10.00");

        JsonNode r = report(2024);

        money(r, "missing.count", "0");
        money(r, "missing.moneyOut", "0");
        assertThat(at(r, "missing.transactions").size()).isZero();
    }

    @Test
    void missing_itemFromTheSameMonthOfAnotherYearIsWrongMonth() throws Exception {
        long itemId = item(2023, 3, "Food/Groceries");
        transaction("EXPENSE", "2024-03-05", "last year's item", "12.00", section(2023, 3, "Food", false), itemId);
        budget(2024, 3);

        JsonNode r = report(2024);

        money(r, "missing.count", "1");
        assertThat(at(r, "missing.transactions.0.reason").asString()).isEqualTo("WRONG_MONTH");
    }

    // ---- empty years and validation ----

    @Test
    void ac40_yearWithoutBudgets_showsMissingBalanceAndFundWithoutMonths() throws Exception {
        account("A", "1000.00", "2023-06-01");
        long fund = fund("Emergency", null);
        fundDeposit(fund, "400.00", "2023-06-02");
        transaction("EXPENSE", "2024-05-01", "loose", "80.00", null, null);

        JsonNode r = report(2024);

        assertThat(r.get("hasBudgets").asBoolean()).isFalse();
        money(r, "missing.count", "1");
        money(r, "savingsBalance.start", "1000");
        money(r, "savingsBalance.end", "1000");
        money(r, "emergencyFund.balance", "400");
        isNull(r, "emergencyFund.monthsCovered");
        isNull(r, "emergencyFund.averageMonthlyLivingCosts");
    }

    @Test
    void ac40_emptyYearReturnsZerosEmptyListsAndNulls() throws Exception {
        JsonNode r = report(2019);
        assertThat(r.get("year").asInt()).isEqualTo(2019);
        assertThat(r.get("hasBudgets").asBoolean()).isFalse();
        money(r, "totalSaved", "0");
        money(r, "earnedIncome", "0");
        isNull(r, "savingsRate");
        isNull(r, "savingsBalance");
        isNull(r, "emergencyFund");
        for (String list : new String[] {"movedInItems", "takenOutItems", "incomeSections", "livingSections",
                "plansTooLow", "plansTooHigh", "missing.transactions", "needsLink.transactions",
                "possibleTransfers.transactions", "paidFromSavings.funds"}) {
            assertThat(at(r, list).size()).as(list).isZero();
        }
    }

    @ParameterizedTest
    @CsvSource({"1800,400", "1899,400", "2201,400", "1900,200", "2200,200"})
    void ac44_yearOutsideRangeIs400(int year, int expected) throws Exception {
        int actual = mockMvc.perform(get("/api/budgets/" + year + "/report")).andReturn().getResponse().getStatus();
        assertThat(actual).isEqualTo(expected);
    }
}
