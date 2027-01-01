package com.budget.integration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Purchases linked as savings deposits (AC-64 to AC-66). All figures are made up. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PurchasesAsDepositsApiTest extends YearReportTestSupport {

    private long bank() throws Exception {
        return account("Bank", "10000.00", "2020-01-01");
    }

    private long deposited(long bank, String date, String path, String amount) throws Exception {
        long id = expense(date, path, amount);
        linkAccount(id, bank, "DEPOSIT");
        return id;
    }

    private static List<Long> ids(JsonNode report) {
        List<Long> ids = new ArrayList<>();
        for (JsonNode t : at(report, "purchasesAsDeposits.transactions")) {
            ids.add(t.get("id").asLong());
        }
        return ids;
    }

    private static void nothingFlagged(JsonNode report) {
        money(report, "purchasesAsDeposits.amount", "0");
        assertThat(ids(report)).isEmpty();
    }

    @Test
    void ac64_aPurchaseAmongOtherGroceriesIsListed_andNoFigureDependsOnIt() throws Exception {
        long bank = bank();
        income("2024-02-01", "Income/Salary", "1000.00");
        expense("2024-02-02", "Food/Groceries", "300.00");
        long id = deposited(bank, "2024-02-03", "Food/Groceries", "250.00");

        JsonNode r = report(2024);

        money(r, "purchasesAsDeposits.amount", "250");
        assertThat(ids(r)).containsExactly(id);
        JsonNode t = at(r, "purchasesAsDeposits.transactions.0");
        assertThat(t.get("date").asString()).isEqualTo("2024-02-03");
        assertThat(t.get("merchant").asString()).isEqualTo("Food/Groceries");
        assertThat(t.get("type").asString()).isEqualTo("EXPENSE");
        money(t, "amount", "250");
        assertThat(t.get("sectionName").asString()).isEqualTo("Food");
        assertThat(t.get("itemName").asString()).isEqualTo("Groceries");
        assertThat(t.get("reason").asString()).isEqualTo("PURCHASE_AS_DEPOSIT");
        // it is still "moved in": a warning changes no total
        money(r, "movedIn", "250");
        money(r, "livingCosts", "300");
        money(r, "earnedIncome", "1000");
        money(r, "needsLink.amount", "0");
        money(r, "totalSaved", "700");
        money(r, "leftOver", "450");
        money(r, "livingSections.0.amount", "300");
    }

    @Test
    void ac64_severalPurchasesNewestFirst_acrossMonthsAndNameCase() throws Exception {
        long bank = bank();
        // the only real groceries are in March, under another spelling
        expense("2024-03-02", "food/GROCERIES", "0.01");
        long january = deposited(bank, "2024-01-03", "Food/Groceries", "250.10");
        long may = deposited(bank, "2024-05-03", "Food/Groceries", "0.15");
        expense("2024-02-02", "Home/Repairs", "10.00");
        long february = deposited(bank, "2024-02-03", "Home/Repairs", "4.00");

        JsonNode r = report(2024);

        assertThat(ids(r)).containsExactly(may, february, january);
        money(r, "purchasesAsDeposits.amount", "254.25");
    }

    @Test
    void ac65_anItemUsedOnlyForTransfersIsNotFlagged() throws Exception {
        long bank = bank();
        deposited(bank, "2024-01-03", "Misc/Transfer", "250.00");
        deposited(bank, "2024-02-03", "Misc/Transfer", "250.00");
        // living costs on another item of the section, and on this item in another year, do not count
        expense("2024-01-04", "Misc/Other", "80.00");
        expense("2023-01-04", "Misc/Transfer", "80.00");

        JsonNode r = report(2024);

        nothingFlagged(r);
        money(r, "movedIn", "500");
    }

    @Test
    void ac65_theSavingsSectionIsNeverFlagged() throws Exception {
        long bank = bank();
        // paid from savings: a living cost, also under Savings
        linkAccount(expense("2024-01-03", "Savings/Pot", "90.00"), bank, "WITHDRAWAL");
        deposited(bank, "2024-01-04", "Savings/Pot", "250.00");
        long padded = item(2024, 2, " savings ", "Pot", false);
        long section = section(2024, 2, " savings ", false);
        linkAccount(transaction("EXPENSE", "2024-02-03", "w", "90.00", section, padded), bank, "WITHDRAWAL");
        linkAccount(transaction("EXPENSE", "2024-02-04", "d", "250.00", section, padded), bank, "DEPOSIT");

        JsonNode r = report(2024);

        nothingFlagged(r);
        money(r, "livingCosts", "180");
    }

    @Test
    void ac66_refundsDownToZeroOrBelowAreNotFlagged_oneCentAboveIs() throws Exception {
        long bank = bank();
        expense("2024-01-03", "Home/Repairs", "100.00");
        income("2024-02-03", "Home/Repairs", "100.00");
        long id = deposited(bank, "2024-03-03", "Home/Repairs", "250.00");

        nothingFlagged(report(2024));

        income("2024-04-03", "Home/Repairs", "20.00");
        nothingFlagged(report(2024));

        expense("2024-05-03", "Home/Repairs", "20.01");
        assertThat(ids(report(2024))).containsExactly(id);
    }

    @Test
    void anAmountStillToLinkIsNotALivingCost() throws Exception {
        long bank = bank();
        long fund = fund("F", null);
        linkFund(expense("2024-01-03", "Misc/Transfer", "100.00"), fund, "DEPOSIT_ALLOCATED");
        deposited(bank, "2024-01-04", "Misc/Transfer", "250.00");

        JsonNode r = report(2024);

        nothingFlagged(r);
        money(r, "needsLink.amount", "100");
    }

    @Test
    void excludedItemsWrongMonthsAndWithdrawalsAreNeverFlagged() throws Exception {
        long bank = bank();
        long hidden = item(2024, 1, "Misc/Hidden");
        long section = section(2024, 1, "Misc", false);
        linkAccount(transaction("EXPENSE", "2024-01-05", "x", "10.00", section, hidden), bank, "DEPOSIT");
        linkAccount(transaction("EXPENSE", "2024-06-05", "wrong month", "10.00", section, hidden), bank, "DEPOSIT");
        transaction("EXPENSE", "2024-01-06", "cost", "10.00", section, hidden);
        exclude(hidden);
        linkAccount(expense("2024-01-07", "Food/Groceries", "40.00"), bank, "WITHDRAWAL");

        nothingFlagged(report(2024));
    }

    @Test
    void aFundWithdrawalLinkDoesNotHideThePurchase() throws Exception {
        long bank = bank();
        long fund = fund("F", null);
        fundDeposit(fund, "500.00", "2023-01-01");
        expense("2024-01-03", "Food/Groceries", "10.00");
        long id = deposited(bank, "2024-01-04", "Food/Groceries", "250.00");
        linkFund(id, fund, "WITHDRAWAL");

        assertThat(ids(report(2024))).containsExactly(id);
    }

    @Test
    void anotherYearsPurchaseStaysInItsYear() throws Exception {
        long bank = bank();
        expense("2024-01-03", "Food/Groceries", "10.00");
        long last = deposited(bank, "2024-12-31", "Food/Groceries", "25.00");
        expense("2025-01-03", "Food/Groceries", "10.00");
        long next = deposited(bank, "2025-01-01", "Food/Groceries", "35.00");

        assertThat(ids(report(2024))).containsExactly(last);
        assertThat(ids(report(2025))).containsExactly(next);
    }
}
