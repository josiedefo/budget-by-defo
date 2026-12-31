package com.budget.integration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The warning about possible transfers from savings (AC-64 to AC-70). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class YearReportPossibleTransferApiTest extends YearReportTestSupport {

    /** Every figure the report calculates; a warning must not move any of them. */
    private static final String[] TOTALS = {"earnedIncome", "livingCosts", "leftOver", "movedIn", "takenOut",
            "totalSaved", "needsLink.amount", "paidFromSavings.amount"};

    private static List<String> values(JsonNode report, String field) {
        List<String> values = new ArrayList<>();
        for (JsonNode row : report.get("possibleTransfers").get("transactions")) {
            values.add(row.get(field).asString());
        }
        return values;
    }

    private long fixtureVPlusTransfer() throws Exception {
        fixtureV();
        return income("2023-01-20", "Income/From savings", "1000.00");
    }

    private long accountId() throws Exception {
        return call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/savings/accounts"),
                null).get(0).get("id").asLong();
    }

    private long fundId() throws Exception {
        return call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/savings/funds"),
                null).get(0).get("id").asLong();
    }

    @Test
    void ac64_unlinkedTransferIsListedAndCountsAsIncome() throws Exception {
        long id = fixtureVPlusTransfer();

        JsonNode r = report(2023);

        money(r, "earnedIncome", "101000");
        money(r, "leftOver", "6200");
        money(r, "takenOut", "2000");
        money(r, "totalSaved", "13200");
        money(r, "possibleTransfers.amount", "1000");
        assertThat(at(r, "possibleTransfers.transactions").size()).isEqualTo(1);
        assertThat(at(r, "possibleTransfers.transactions.0.id").asLong()).isEqualTo(id);
        assertThat(at(r, "possibleTransfers.transactions.0.reason").asString()).isEqualTo("POSSIBLE_TRANSFER");
        assertThat(at(r, "possibleTransfers.transactions.0.sectionName").asString()).isEqualTo("Income");
        assertThat(at(r, "possibleTransfers.transactions.0.itemName").asString()).isEqualTo("From savings");
        assertThat(at(r, "possibleTransfers.transactions.0.date").asString()).isEqualTo("2023-01-20");
        assertThat(r.has("fundOnlyIncome")).isFalse();
    }

    @Test
    void ac65_linkingAsWithdrawalClearsTheWarning() throws Exception {
        long id = fixtureVPlusTransfer();
        linkAccount(id, accountId(), "WITHDRAWAL");

        JsonNode r = report(2023);

        money(r, "possibleTransfers.amount", "0");
        assertThat(at(r, "possibleTransfers.transactions").size()).isZero();
        money(r, "earnedIncome", "100000");
        money(r, "takenOut", "3000");
        money(r, "totalSaved", "12200");
    }

    @Test
    void ac66_linkedAsDeposit() throws Exception {
        long id = fixtureVPlusTransfer();
        linkAccount(id, accountId(), "DEPOSIT");

        JsonNode r = report(2023);

        money(r, "earnedIncome", "101000");
        money(r, "totalSaved", "13200");
        money(r, "possibleTransfers.amount", "1000");
        assertThat(values(r, "reason")).containsExactly("LINKED_AS_DEPOSIT");

        // a fund link next to the deposit does not change the reason (first match)
        linkFund(id, fundId(), "WITHDRAWAL");
        assertThat(values(report(2023), "reason")).containsExactly("LINKED_AS_DEPOSIT");
    }

    @Test
    void ac66_linkedOnlyAsFundDeposit() throws Exception {
        long id = fixtureVPlusTransfer();
        linkFund(id, fundId(), "DEPOSIT_ALLOCATED");

        JsonNode r = report(2023);

        money(r, "earnedIncome", "101000");
        money(r, "totalSaved", "13200");
        money(r, "possibleTransfers.amount", "1000");
        assertThat(values(r, "reason")).containsExactly("FUND_ONLY");
    }

    @Test
    void ac67_onlyTheFourTransferNames() throws Exception {
        String[] names = {"From Njangui Savings", "From Emergency Savings", "From Buying Car Fund",
                "from extra savings", "From Taxes", "From Tax Refund", "Josie Salary", "Interest from savings"};
        for (String name : names) {
            income("2024-01-05", "Income/" + name, "100.00");
        }

        JsonNode r = report(2024);

        money(r, "possibleTransfers.amount", "400");
        assertThat(values(r, "itemName")).containsExactlyInAnyOrder("From Njangui Savings", "From Emergency Savings",
                "From Buying Car Fund", "from extra savings");
        money(r, "earnedIncome", "800");
        money(r, "totalSaved", "800");
    }

    @ParameterizedTest(name = "[{0}] flagged: {1}")
    @CsvSource(ignoreLeadingAndTrailingWhitespace = true, value = {
        "'From savings', true",
        "'FROM SAVINGS', true",
        "'from saving', true",
        "'From Fund', true",
        "'From FUNDS', true",
        "'  From Emergency Savings  ', true",
        "'From    Buying   Car    Fund', true",
        "'From Vacation Savings', true",
        "'From Savings Account', true",
        "'From Emergency-Fund', true",
        "'From Pension Fund', true",
        "'From Fundraiser', false",
        "'From Refund', false",
        "'From Tax Refund', false",
        "'Fromage fund', false",
        "'From Savingsbank', false",
        "'From Taxes', false",
        "'From Pat&JS LLC', false",
        "'From Vacation', false",
        "'From', false",
        "'Savings', false",
        "'Savings From Work', false",
        "'Fund from Dad', false",
        "'Transfer from savings', false",
        "'Interest from savings', false",
        "'Patrick Salary', false",
    })
    void nameRule(String name, boolean flagged) throws Exception {
        income("2024-01-05", "Income/" + name, "100.00");

        JsonNode r = report(2024);

        money(r, "possibleTransfers.amount", flagged ? "100" : "0");
        money(r, "earnedIncome", "100");
        money(r, "totalSaved", "100");
        money(r, "takenOut", "0");
    }

    @ParameterizedTest(name = "{0}, account {1}, fund {2} -> {3}")
    @CsvSource(nullValues = "-", value = {
        "From Car Fund, -,          -,                 POSSIBLE_TRANSFER",
        "From Car Fund, -,          WITHDRAWAL,        FUND_ONLY",
        "From Car Fund, -,          DEPOSIT_ALLOCATED, FUND_ONLY",
        "From Car Fund, DEPOSIT,    -,                 LINKED_AS_DEPOSIT",
        "From Car Fund, DEPOSIT,    WITHDRAWAL,        LINKED_AS_DEPOSIT",
        "From Car Fund, DEPOSIT,    DEPOSIT_ALLOCATED, LINKED_AS_DEPOSIT",
        "From Car Fund, WITHDRAWAL, -,                 -",
        "From Car Fund, WITHDRAWAL, WITHDRAWAL,        -",
        "From Car Fund, WITHDRAWAL, DEPOSIT_ALLOCATED, -",
        "Salary,        -,          -,                 -",
        "Salary,        -,          WITHDRAWAL,        FUND_ONLY",
        "Salary,        -,          DEPOSIT_ALLOCATED, -",
        "Salary,        DEPOSIT,    -,                 -",
        "Salary,        DEPOSIT,    WITHDRAWAL,        -",
        "Salary,        WITHDRAWAL, WITHDRAWAL,        -",
    })
    void reasonsByLinks(String name, String accountLink, String fundLink, String reason) throws Exception {
        long account = account("A", "10000.00", "2023-12-31");
        long fund = fund("F", null);
        fundDeposit(fund, "1000.00", "2023-12-31");
        long id = income("2024-04-10", "Income/" + name, "100.00");
        if (accountLink != null) {
            linkAccount(id, account, accountLink);
        }
        if (fundLink != null) {
            linkFund(id, fund, fundLink);
        }

        JsonNode r = report(2024);

        if (reason == null) {
            money(r, "possibleTransfers.amount", "0");
            assertThat(values(r, "reason")).isEmpty();
        } else {
            money(r, "possibleTransfers.amount", "100");
            assertThat(values(r, "reason")).containsExactly(reason);
        }
        // the treatment comes from the account link alone, whatever the warning says
        money(r, "takenOut", "WITHDRAWAL".equals(accountLink) ? "100" : "0");
        money(r, "earnedIncome", "WITHDRAWAL".equals(accountLink) ? "0" : "100");
        money(r, "needsLink.amount", "0");
        money(r, "missing.count", "0");
    }

    @Test
    void aFlagChangesNoTotal_sameDataUnderAPlainName() throws Exception {
        for (int month = 1; month <= 3; month++) {
            plan(2023, month, "Income/Gift", "500");
            income("2023-0" + month + "-05", "Income/Gift", "100.00");
            plan(2024, month, "Income/From Gift Fund", "500");
            income("2024-0" + month + "-05", "Income/From Gift Fund", "100.00");
        }

        JsonNode plain = report(2023);
        JsonNode flagged = report(2024);

        money(plain, "possibleTransfers.amount", "0");
        money(flagged, "possibleTransfers.amount", "300");
        for (String total : TOTALS) {
            assertThat(dec(flagged, total)).as(total).isEqualByComparingTo(dec(plain, total));
        }
        money(flagged, "plansTooHigh.0.missedAmount", "1200");
        money(plain, "plansTooHigh.0.missedAmount", "1200");
    }

    @Test
    void partlyLinkedItem_listsOnlyTheUnlinkedOnesNewestFirst_acrossMonths() throws Exception {
        long account = account("A", "10000.00", "2023-12-31");
        long early = income("2024-01-05", "Income/From Car Fund", "10.00");
        long linked = income("2024-02-05", "Income/From Car Fund", "20.00");
        long late = income("2024-03-05", "Income/FROM CAR FUND", "30.00");
        linkAccount(linked, account, "WITHDRAWAL");

        JsonNode r = report(2024);

        money(r, "possibleTransfers.amount", "40");
        assertThat(values(r, "id")).containsExactly(String.valueOf(late), String.valueOf(early));
        money(r, "takenOut", "20");
        money(r, "earnedIncome", "40");
    }

    @Test
    void ac68_oneListWithBothKinds_eachOnce() throws Exception {
        long transfer = fixtureVPlusTransfer();
        long salary = income("2023-01-21", "Income/Salary", "700.00");
        linkFund(salary, fundId(), "WITHDRAWAL");

        JsonNode r = report(2023);

        money(r, "possibleTransfers.amount", "1700");
        assertThat(values(r, "id")).containsExactly(String.valueOf(salary), String.valueOf(transfer));
        assertThat(values(r, "reason")).containsExactly("FUND_ONLY", "POSSIBLE_TRANSFER");
        money(r, "needsLink.amount", "0");
        money(r, "missing.count", "0");
    }

    @Test
    void ac69_fixtureValoneHasNoPossibleTransfer() throws Exception {
        fixtureV();
        JsonNode r = report(2023);
        money(r, "possibleTransfers.amount", "0");
        assertThat(at(r, "possibleTransfers.transactions").size()).isZero();
    }

    @Test
    void ac70_expensesExcludedSavingsSectionAndWrongMonthAreNeverListed() throws Exception {
        // expenses on an income item and on an ordinary item
        expense("2024-01-05", "Income/From savings", "11.00");
        expense("2024-01-05", "Misc/From savings", "12.00");
        // excluded item
        long excluded = item(2024, 1, "Income/From old savings");
        exclude(excluded);
        transaction("INCOME", "2024-01-06", "excluded", "13.00", section(2024, 1, "Income", true), excluded);
        // Savings section, and another section that is not an income section
        income("2024-01-07", "Savings/From savings", "14.00");
        income("2024-01-08", "Misc/From Other Fund", "15.00");
        // dated in another month than its item
        transaction("INCOME", "2024-03-09", "wrong month", "16.00", section(2024, 1, "Income", true),
                item(2024, 1, "Income/From savings"));

        JsonNode r = report(2024);

        money(r, "possibleTransfers.amount", "0");
        assertThat(at(r, "possibleTransfers.transactions").size()).isZero();
        money(r, "missing.count", "1");
        assertThat(at(r, "missing.transactions.0.merchant").asString()).isEqualTo("wrong month");
    }
}
