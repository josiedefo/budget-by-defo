package com.budget.integration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** "Where was the plan wrong?" (AC-25 to AC-34). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class YearReportPlanMissApiTest extends YearReportTestSupport {

    private static String day(int year, int month) {
        return String.format("%d-%02d-05", year, month);
    }

    private static JsonNode tooLow(JsonNode report, String item) {
        return row(report.get("plansTooLow"), "itemName", item);
    }

    private static JsonNode tooHigh(JsonNode report, String item) {
        return row(report.get("plansTooHigh"), "itemName", item);
    }

    private void months(int count, String path, String planned, String actual) throws Exception {
        for (int month = 1; month <= count; month++) {
            plan(2024, month, path, planned);
            if (actual != null) {
                if (path.startsWith("Income/")) {
                    income(day(2024, month), path, actual);
                } else {
                    expense(day(2024, month), path, actual);
                }
            }
        }
    }

    @Test
    void ac25_groceriesTooLow() throws Exception {
        for (int month = 1; month <= 12; month++) {
            plan(2024, month, "Food/Groceries", "600");
            expense(day(2024, month), "Food/Groceries", month <= 10 ? "750.00" : "600.00");
        }

        JsonNode r = report(2024);

        JsonNode miss = tooLow(r, "Groceries");
        assertThat(miss).isNotNull();
        assertThat(miss.get("sectionName").asString()).isEqualTo("Food");
        assertThat(miss.get("kind").asString()).isEqualTo("LIVING");
        money(miss, "monthsMissed", "10");
        money(miss, "monthsCompared", "12");
        money(miss, "missedAmount", "1500");
        money(miss, "averageActual", "725");
        money(miss, "averagePlanned", "600");
        assertThat(tooHigh(r, "Groceries")).isNull();
    }

    @ParameterizedTest(name = "planned {0}, actual {1}: low={2}, high={3}")
    @CsvSource(nullValues = "-", value = {
        "600, 660,   false, false",
        "600, 661,   true,  false",
        "600, 660.01,true,  false",
        "600, 540,   false, false",
        "600, 539,   false, true",
        "50,  69,    false, false",
        "50,  70,    true,  false",
        "50,  31,    false, false",
        "50,  30,    false, true",
        "0,   20,    true,  false",
        "0,   19.99, false, false",
        "200, -,     false, true",
    })
    void ac26_ac27_missBoundaries(String planned, String actual, boolean low, boolean high) throws Exception {
        months(3, "Misc/X", planned, actual);

        JsonNode r = report(2024);

        assertThat(tooLow(r, "X") != null).as("too low").isEqualTo(low);
        assertThat(tooHigh(r, "X") != null).as("too high").isEqualTo(high);
    }

    @Test
    void ac28_threeMissesAreNeeded_inEachDirection() throws Exception {
        months(2, "Misc/Two over", "100", "200.00");
        months(3, "Misc/Three over", "100", "200.00");
        months(2, "Misc/Two under", "100", "10.00");
        months(3, "Misc/Three under", "100", "10.00");
        // two over and two under: neither direction reaches three
        for (int month = 1; month <= 4; month++) {
            plan(2024, month, "Misc/Mixed", "100");
            expense(day(2024, month), "Misc/Mixed", month <= 2 ? "200.00" : "10.00");
        }

        JsonNode r = report(2024);

        assertThat(tooLow(r, "Two over")).isNull();
        assertThat(tooLow(r, "Three over")).isNotNull();
        assertThat(tooHigh(r, "Two under")).isNull();
        assertThat(tooHigh(r, "Three under")).isNotNull();
        assertThat(tooLow(r, "Mixed")).isNull();
        assertThat(tooHigh(r, "Mixed")).isNull();
    }

    @Test
    void ac29_tooHigh_andListsSortByMissedAmount() throws Exception {
        months(4, "Misc/Clothing", "200", "100.00");
        months(4, "Misc/Bigger", "500", "100.00");

        JsonNode r = report(2024);

        JsonNode miss = tooHigh(r, "Clothing");
        money(miss, "monthsMissed", "4");
        money(miss, "monthsCompared", "4");
        money(miss, "missedAmount", "400");
        assertThat(at(r, "plansTooHigh.0.itemName").asString()).isEqualTo("Bigger");
    }

    @Test
    void ac30_incomeAndSavingsAboveThePlanAreNotListed() throws Exception {
        months(5, "Income/Salary", "1000", "2000.00");
        months(5, "Savings/Roth IRA", "250", "500.00");

        JsonNode r = report(2024);

        assertThat(tooLow(r, "Salary")).isNull();
        assertThat(tooHigh(r, "Salary")).isNull();
        assertThat(tooLow(r, "Roth IRA")).isNull();
        assertThat(tooHigh(r, "Roth IRA")).isNull();
    }

    @Test
    void ac30_incomeAndSavingsBelowThePlanAreListedAndLabelled() throws Exception {
        months(3, "Income/Salary", "1000", "500.00");
        months(3, "Savings/Roth IRA", "250", null);

        JsonNode r = report(2024);

        assertThat(tooHigh(r, "Salary").get("kind").asString()).isEqualTo("INCOME");
        assertThat(tooHigh(r, "Roth IRA").get("kind").asString()).isEqualTo("SAVINGS");
    }

    @Test
    void savingOnlyItemOutsideTheSavingsSectionIsKindSavings() throws Exception {
        long account = account("A", "0.00", "2023-12-31");
        for (int month = 1; month <= 3; month++) {
            plan(2024, month, "Misc/Stash", "100");
            linkAccount(expense(day(2024, month), "Misc/Stash", "500.00"), account, "DEPOSIT");
            plan(2024, month, "Misc/Small stash", "400");
            linkAccount(expense(day(2024, month), "Misc/Small stash", "100.00"), account, "DEPOSIT");
        }

        JsonNode r = report(2024);

        assertThat(tooLow(r, "Stash")).as("savings above plan is not a miss").isNull();
        assertThat(tooHigh(r, "Small stash").get("kind").asString()).isEqualTo("SAVINGS");
    }

    @Test
    void ac31_unlinkedSavingsOnPlanIsNotAMiss() throws Exception {
        for (int month = 1; month <= 12; month++) {
            plan(2024, month, "Savings/Roth IRA", "250");
            expense(day(2024, month), "Savings/Roth IRA", "250.00");
        }

        JsonNode r = report(2024);

        assertThat(tooLow(r, "Roth IRA")).isNull();
        assertThat(tooHigh(r, "Roth IRA")).isNull();
    }

    @Test
    void ac32_transferFromSavingsCannotHideAShortfall() throws Exception {
        long account = account("A", "10000.00", "2023-12-31");
        for (int month = 1; month <= 3; month++) {
            plan(2024, month, "Income/Salary", "5000");
            income(day(2024, month), "Income/Salary", "4000.00");
            linkAccount(income(day(2024, month), "Income/Salary", "1000.00"), account, "WITHDRAWAL");
        }

        JsonNode miss = tooHigh(report(2024), "Salary");

        assertThat(miss).isNotNull();
        money(miss, "monthsMissed", "3");
        money(miss, "missedAmount", "3000");
        money(miss, "averageActual", "4000");
    }

    @Test
    void ac33_itemHoldingOnlyTransfersFromSavingsIsNeverAMiss() throws Exception {
        long account = account("A", "10000.00", "2023-12-31");
        for (int month = 1; month <= 4; month++) {
            plan(2024, month, "Income/From savings", "500");
            linkAccount(income(day(2024, month), "Income/From savings", "100.00"), account, "WITHDRAWAL");
        }

        JsonNode r = report(2024);

        assertThat(tooLow(r, "From savings")).isNull();
        assertThat(tooHigh(r, "From savings")).isNull();
    }

    @Test
    void ac34_monthsThatHaveNotStartedAreNeverMisses() throws Exception {
        LocalDate today = LocalDate.now();
        for (int month = 1; month <= 12; month++) {
            plan(today.getYear(), month, "Misc/Planned", "600");
            plan(today.getYear() + 1, month, "Misc/Planned", "600");
        }

        JsonNode miss = tooHigh(report(today.getYear()), "Planned");

        if (today.getMonthValue() >= 3) {
            money(miss, "monthsMissed", String.valueOf(today.getMonthValue()));
            money(miss, "monthsCompared", String.valueOf(today.getMonthValue()));
        } else {
            assertThat(miss).isNull();
        }
        JsonNode future = report(today.getYear() + 1);
        assertThat(tooHigh(future, "Planned")).isNull();
    }

    @Test
    void excludedItemsAreNotCompared() throws Exception {
        months(3, "Misc/Hidden", "600", null);
        for (int month = 1; month <= 3; month++) {
            exclude(item(2024, month, "Misc/Hidden"));
        }

        assertThat(tooHigh(report(2024), "Hidden")).isNull();
    }
}
