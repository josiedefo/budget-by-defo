package com.budget.integration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Net worth in the year report: spec 2026-12-31-net-worth-and-savings-by-goal, part 1. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class NetWorthReportApiTest extends NetWorthTestSupport {

    // ---- fixture N ----

    @Test
    void ac1_ac2_fixtureN_everyFigureToTheCent() throws Exception {
        fixtureN();

        JsonNode r = report(2024);

        assertThat(at(r, "netWorth.startDate").asString()).isEqualTo("2023-12-31");
        assertThat(at(r, "netWorth.endDate").asString()).isEqualTo("2024-12-31");
        totals(r, "355000.00", "381000.00", "26000.00");
        savings(r, "90000.00", "92000.00", "2000.00");
        assertThat(rowNames(r)).containsExactly("Home", "Cars", "Retirement", "Mortgage", "Student loan");
        String[][] expected = {
                {"Home", "false", "400000", "400000", "0", "2023-12-31", "2024-12-31"},
                {"Cars", "false", "20000", "17000", "-3000", "2023-12-31", "2024-12-31"},
                {"Retirement", "false", "150000", "168000", "18000", "2023-12-31", "2024-12-31"},
                {"Mortgage", "true", "280000", "271000", "9000", "2023-12-31", "2024-12-31"},
                {"Student loan", "true", "25000", "25000", "0", "2023-12-31", "2023-12-31"}};
        for (String[] e : expected) {
            JsonNode row = netWorthRow(r, e[0]);
            assertThat(row.get("owed").asBoolean()).isEqualTo(Boolean.parseBoolean(e[1]));
            money(row, "start", e[2]);
            money(row, "end", e[3]);
            money(row, "change", e[4]);
            assertThat(row.get("startValueDate").asString()).isEqualTo(e[5]);
            assertThat(row.get("endValueDate").asString()).isEqualTo(e[6]);
        }
        addsUp(r);
    }

    @Test
    void ac3_yearsBeforeAndAfterFixtureN_andOneEndIsTheNextStart() throws Exception {
        fixtureN();

        JsonNode y2023 = report(2023);
        totals(y2023, null, "355000", null);
        savings(y2023, "90000", "90000", "0");
        assertThat(rowNames(y2023)).hasSize(5);
        for (JsonNode row : at(y2023, "netWorth.items")) {
            assertThat(row.get("start").isNull()).isTrue();
            assertThat(row.get("startValueDate").isNull()).isTrue();
            assertThat(row.get("change").isNull()).isTrue();
            assertThat(row.get("end").isNull()).isFalse();
        }

        JsonNode y2024 = report(2024);
        JsonNode y2025 = report(2025);
        totals(y2025, "381000", "381000", "0");
        savings(y2025, "92000", "92000", "0");
        for (JsonNode row : at(y2025, "netWorth.items")) {
            assertThat(row.get("startValueDate").asString()).isEqualTo(row.get("endValueDate").asString());
        }
        addsUp(y2025);

        isNull(report(2022), "netWorth");

        assertThat(dec(y2023, "netWorth.end")).isEqualByComparingTo("355000");
        assertThat(dec(y2024, "netWorth.start")).isEqualByComparingTo(dec(y2023, "netWorth.end"));
        assertThat(dec(y2025, "netWorth.start")).isEqualByComparingTo(dec(y2024, "netWorth.end"));
        assertThat(dec(y2024, "netWorth.savings.start")).isEqualByComparingTo(dec(y2023, "netWorth.savings.end"));
        assertThat(dec(y2025, "netWorth.savings.start")).isEqualByComparingTo(dec(y2024, "netWorth.savings.end"));
    }

    @Test
    void fixtureN_currentYearCarriesTheLastValuesToToday() throws Exception {
        fixtureN();

        JsonNode r = report(thisYear());

        assertThat(at(r, "netWorth.endDate").asString()).isEqualTo(LocalDate.now().toString());
        totals(r, "381000", "381000", "0");
    }

    // ---- fixture D ----

    private long[] fixtureD() throws Exception {
        long bank = account("Bank", "90000.00", "2023-12-31");
        accountDeposit(bank, "2000.00", "2024-05-01");
        long boat = addItem("Boat", false);
        long oldCar = addItem("Old car", false);
        long loan = addItem("Car loan", true);
        save(entry(boat, "2024-01-01", "0"), entry(boat, "2024-06-10", "30000"),
                entry(oldCar, "2024-01-01", "8000"), entry(oldCar, "2024-08-01", "0"),
                entry(loan, "2024-01-01", "5000"), entry(loan, "2024-11-30", "0"));
        return new long[] {boat, oldCar, loan};
    }

    @Test
    void ac4_fixtureD_boughtSoldAndPaidOff() throws Exception {
        fixtureD();

        JsonNode r = report(2024);

        totals(r, "93000.00", "122000.00", "29000.00");
        savings(r, "90000", "92000", "2000");
        money(netWorthRow(r, "Boat"), "change", "30000");
        money(netWorthRow(r, "Boat"), "start", "0");
        money(netWorthRow(r, "Old car"), "change", "-8000");
        money(netWorthRow(r, "Old car"), "end", "0");
        money(netWorthRow(r, "Car loan"), "change", "5000");
        money(netWorthRow(r, "Car loan"), "end", "0");
        addsUp(r);

        JsonNode after = report(2025);
        assertThat(rowNames(after)).containsExactly("Boat");
        totals(after, "122000", "122000", "0");
    }

    @Test
    void ac5_theYearBeforeNeitherShowsNorAsksForTheBoat() throws Exception {
        fixtureD();

        JsonNode r = report(2023);

        assertThat(rowNames(r)).containsExactly("Old car", "Car loan");
        totals(r, null, "93000", null);
        savings(r, "90000", "90000", "0");
    }

    // ---- which value counts ----

    @Test
    void ac6_onlyTheValueInForceAtEachDateCounts() throws Exception {
        FixtureN n = fixtureN();
        value(n.home(), "2024-07-03", "410000");

        JsonNode unchanged = report(2024);
        totals(unchanged, "355000", "381000", "26000");
        money(netWorthRow(unchanged, "Home"), "end", "400000");

        value(n.home(), "2024-12-31", "null");
        JsonNode r = report(2024);
        money(netWorthRow(r, "Home"), "end", "410000");
        assertThat(netWorthRow(r, "Home").get("endValueDate").asString()).isEqualTo("2024-07-03");
        totals(r, "355000", "391000", "36000");
    }

    @Test
    void aValueOnDecember30OrDecember31IsInTheYear_andOneOnJanuary2BelongsToIt() throws Exception {
        long home = addItem("Home", false);
        value(home, "2023-12-30", "100");
        value(home, "2024-01-02", "200");

        JsonNode r = report(2024);

        totals(r, "100", "200", "100");
        totals(report(2023), null, "100", null);
    }

    @Test
    void aFirstValueAfterTheEndIsNotPartOfTheYearAndNotAskedFor() throws Exception {
        long home = addItem("Home", false);
        long later = addItem("Later", false);
        value(home, "2023-01-05", "100");
        value(later, "2025-03-01", "999");

        assertThat(rowNames(report(2024))).containsExactly("Home");
        totals(report(2024), "100", "100", "0");
    }

    @Test
    void zeroAtBothDatesIsNotShown_alsoWithSomethingInBetween() throws Exception {
        long boat = addItem("Boat", false);
        long home = addItem("Home", false);
        value(home, "2023-01-05", "100");
        value(boat, "2024-01-01", "0");
        value(boat, "2024-03-01", "500");
        value(boat, "2024-09-01", "0");

        assertThat(rowNames(report(2024))).containsExactly("Home");
    }

    @Test
    void zeroAtTheEndWithAStartValueIsShown_andZeroStartWithNothingAtEndIsNot() throws Exception {
        long car = addItem("Car", false);
        value(car, "2024-01-01", "700");
        value(car, "2024-02-01", "0");

        JsonNode r = report(2024);

        assertThat(rowNames(r)).containsExactly("Car");
        totals(r, "700", "0", "-700");
    }

    // ---- zero at the end with no start value ----

    @Test
    void ac12_soldInTheYearWithoutAJan1Value_holdsBackStartAndChange_untilJan1IsEntered() throws Exception {
        fixtureN();
        long oldCar = addItem("Old car", false);
        value(oldCar, "2024-03-10", "8000");
        value(oldCar, "2024-08-01", "0");

        JsonNode r = report(2024);

        totals(r, null, "381000", null);
        JsonNode row = netWorthRow(r, "Old car");
        assertThat(row).as("the sold item stays").isNotNull();
        money(row, "end", "0");
        assertThat(row.get("endValueDate").asString()).isEqualTo("2024-08-01");
        for (String field : new String[] {"start", "startValueDate", "change"}) {
            assertThat(row.get(field).isNull()).as(field).isTrue();
        }

        // "Didn't have it": 0 at both dates, so the item goes and the change is known
        value(oldCar, "2024-01-01", "0");
        JsonNode none = report(2024);
        totals(none, "355000", "381000", "26000");
        assertThat(netWorthRow(none, "Old car")).isNull();

        // a real Jan 1 value counts as the start
        value(oldCar, "2024-01-01", "8000");
        JsonNode had = report(2024);
        totals(had, "363000", "381000", "18000");
        money(netWorthRow(had, "Old car"), "change", "-8000");
        addsUp(had);
    }

    @Test
    void ac12_aDebtPaidOffInTheYearWithoutAJan1Value_holdsBackStartAndChange() throws Exception {
        fixtureN();
        long loan = addItem("Car loan", true);
        value(loan, "2024-03-10", "5000");
        value(loan, "2024-08-01", "0");

        JsonNode r = report(2024);
        totals(r, null, "381000", null);
        money(netWorthRow(r, "Car loan"), "end", "0");
        assertThat(netWorthRow(r, "Car loan").get("start").isNull()).isTrue();

        value(loan, "2024-01-01", "6000");
        JsonNode fixed = report(2024);
        totals(fixed, "349000", "381000", "32000");
        money(netWorthRow(fixed, "Car loan"), "change", "6000");
        addsUp(fixed);
    }

    @Test
    void aSingleZeroWithNothingEarlierIsNotShownAndAsksForNothing_ownAndOwe() throws Exception {
        fixtureN();
        long boat = addItem("Boat", false);
        long loan = addItem("Car loan", true);
        value(boat, "2024-08-01", "0");
        value(loan, "2024-12-31", "0");

        JsonNode r = report(2024);

        totals(r, "355000", "381000", "26000");
        assertThat(rowNames(r)).doesNotContain("Boat", "Car loan");
        // the year after, the zero is in force on both dates
        assertThat(rowNames(report(2025))).doesNotContain("Boat", "Car loan");
        // the year before, the first value is after the end
        assertThat(rowNames(report(2023))).doesNotContain("Boat", "Car loan");
    }

    @Test
    void aSingleZeroDatedTodayIsNotShownAndNotAskedFor() throws Exception {
        long boat = addItem("Boat", false);
        long home = addItem("Home", false);
        value(home, "2023-01-05", "100");
        value(boat, LocalDate.now().toString(), "0");

        JsonNode r = report(thisYear());

        assertThat(rowNames(r)).containsExactly("Home");
        totals(r, "100", "100", "0");
    }

    @Test
    void twoZerosInTheYearWithNothingEarlierNeedAStartValue() throws Exception {
        fixtureN();
        long boat = addItem("Boat", false);
        value(boat, "2024-03-01", "0");
        value(boat, "2024-08-01", "0");

        JsonNode r = report(2024);

        totals(r, null, "381000", null);
        money(netWorthRow(r, "Boat"), "end", "0");
        assertThat(netWorthRow(r, "Boat").get("start").isNull()).isTrue();

        value(boat, "2024-01-01", "0");
        totals(report(2024), "355000", "381000", "26000");
        assertThat(netWorthRow(report(2024), "Boat")).isNull();
    }

    @Test
    void aSoldItemSeenFromTheYearBeforeAndTheYearAfter_ownAndOwe() throws Exception {
        fixtureN();
        long oldCar = addItem("Old car", false);
        long loan = addItem("Car loan", true);
        save(entry(oldCar, "2024-03-10", "8000"), entry(oldCar, "2024-08-01", "0"),
                entry(loan, "2024-03-10", "5000"), entry(loan, "2024-08-01", "0"));

        JsonNode before = report(2023);
        assertThat(rowNames(before)).hasSize(5).doesNotContain("Old car", "Car loan");
        totals(before, null, "355000", null);

        JsonNode after = report(2025);
        assertThat(rowNames(after)).doesNotContain("Old car", "Car loan");
        totals(after, "381000", "381000", "0");

        // what "Didn't have it" leaves in the year before: still nothing shown or asked for
        save(entry(oldCar, "2024-01-01", "0"), entry(loan, "2024-01-01", "0"));
        assertThat(rowNames(report(2023))).doesNotContain("Old car", "Car loan");
    }

    @Test
    void ac12_missingStartHoldsBackStartAndChange_andNotTheEnd() throws Exception {
        FixtureN n = fixtureN();
        value(n.cars(), "2024-01-01", "null");

        JsonNode r = report(2024);

        totals(r, null, "381000", null);
        savings(r, "90000", "92000", "2000");
        JsonNode cars = netWorthRow(r, "Cars");
        assertThat(cars.get("start").isNull()).isTrue();
        assertThat(cars.get("change").isNull()).isTrue();
        money(cars, "end", "17000");

        // AC-13: what "Didn't have it" saves
        value(n.cars(), "2024-01-01", "0");
        JsonNode fixed = report(2024);
        totals(fixed, "335000", "381000", "46000");
        money(netWorthRow(fixed, "Cars"), "change", "17000");
    }

    @Test
    void ac15_anItemWithoutAnyValueIsAskedForInTheCurrentYearOnly() throws Exception {
        fixtureN();
        addItem("College", false);

        JsonNode current = report(thisYear());
        JsonNode college = netWorthRow(current, "College");
        assertThat(college).isNotNull();
        for (String field : new String[] {"start", "end", "change", "startValueDate", "endValueDate"}) {
            assertThat(college.get(field).isNull()).as(field).isTrue();
        }
        totals(current, "381000", "381000", "0");

        assertThat(netWorthRow(report(2024), "College")).isNull();
        totals(report(2024), "355000", "381000", "26000");
    }

    @Test
    void ac18_moreOwedThanOwnedIsNegative() throws Exception {
        long loan = addItem("Loan", true);
        value(loan, "2024-01-01", "1000.50");
        value(loan, "2024-12-31", "1500.75");

        JsonNode r = report(2024);

        totals(r, "-1000.50", "-1500.75", "-500.25");
        isNull(r, "netWorth.savings");
        money(netWorthRow(r, "Loan"), "change", "-500.25");
    }

    @Test
    void ownItemsComeFirstThenOwedEachByTheOrderAdded() throws Exception {
        long z = addItem("Zed loan", true);
        long b = addItem("Boat", false);
        long a = addItem("Alpha loan", true);
        long c = addItem("Art", false);
        for (long id : new long[] {z, b, a, c}) {
            value(id, "2024-02-02", "1");
        }

        assertThat(rowNames(report(2024))).containsExactly("Boat", "Art", "Zed loan", "Alpha loan");
        List<String> listed = new ArrayList<>();
        netWorthList().get("items").forEach(i -> listed.add(i.get("name").asString()));
        assertThat(listed).containsExactly("Boat", "Art", "Zed loan", "Alpha loan");
    }

    @Test
    void deletingAnItemRemovesItFromEveryYear() throws Exception {
        FixtureN n = fixtureN();

        call(delete("/api/net-worth/items/" + n.home()), null);

        totals(report(2024), "-45000", "-19000", "26000");
        totals(report(2023), null, "-45000", null);
        assertThat(netWorthRow(report(2025), "Home")).isNull();
    }

    // ---- states ----

    @Test
    void ac11_nothingEnteredGivesSavingsAlone() throws Exception {
        fixtureAccounts();

        JsonNode r = report(2024);

        totals(r, null, null, null);
        savings(r, "90000", "92000", "2000");
        assertThat(at(r, "netWorth.items").size()).isZero();
    }

    @Test
    void ac11_itemsWithoutValuesGiveNoNetWorth() throws Exception {
        addItem("Home", false);

        JsonNode r = report(thisYear());

        totals(r, null, null, null);
        isNull(r, "netWorth.savings");
        assertThat(rowNames(r)).containsExactly("Home");
    }

    @Test
    void ac19_futureYearAndEmptyPastYearHaveNoNetWorth() throws Exception {
        fixtureN();

        isNull(report(thisYear() + 1), "netWorth");
        isNull(report(1900), "netWorth");
    }

    @Test
    void ac19_aPastYearWithOnlyExternalOrRemovedAccountsHasNoNetWorth() throws Exception {
        long gone = account("Gone", "10.00", "2020-01-01");
        removeAccount(gone);
        long ira = account("IRA", "10.00", "2020-01-01");
        external(ira, true);

        isNull(report(2024), "netWorth");
        JsonNode current = report(thisYear());
        isNull(current, "netWorth.savings");
        totals(current, null, null, null);
    }

    @Test
    void aPastYearWithAValueButNoAccountEventStillShowsBoth() throws Exception {
        account("Added later", "500.00", "2025-01-01");
        long home = addItem("Home", false);
        value(home, "2023-02-01", "1000");

        JsonNode r = report(2023);

        savings(r, "500", "500", "0");
        totals(r, null, "1500", null);
    }

    @Test
    void aPastYearWithAnAccountEventAndNoValueShowsSavingsOnly() throws Exception {
        account("Bank", "500.00", "2023-12-31");

        JsonNode r = report(2023);

        savings(r, "500", "500", "0");
        totals(r, null, null, null);
    }

    // ---- January 1 and today ----

    @Test
    void ac7_januaryFirstIsStoredAsDecember31_onEveryPath() throws Exception {
        long home = addItem("Home", false);

        // the save's own answer
        JsonNode saved = save(entry(home, "2024-01-01", "100"));
        assertThat(saved.get("items").get(0).get("values").get(0).get("date").asString()).isEqualTo("2023-12-31");
        assertThat(valuesOf(home)).containsExactly("2023-12-31=100.00");

        // replacing from either spelling
        value(home, "2023-12-31", "200");
        assertThat(valuesOf(home)).containsExactly("2023-12-31=200.00");
        value(home, "2024-01-01", "300");
        assertThat(valuesOf(home)).containsExactly("2023-12-31=300.00");

        // the item's own answer after an edit
        JsonNode edited = call(put("/api/net-worth/items/" + home), "{\"name\":\"House\",\"owed\":false}");
        assertThat(edited.get("values").get(0).get("date").asString()).isEqualTo("2023-12-31");

        // deleting through January 1
        value(home, "2024-01-01", "null");
        assertThat(valuesOf(home)).isEmpty();

        // other days of January are kept
        value(home, "2024-01-02", "1");
        value(home, "2024-02-01", "2");
        assertThat(valuesOf(home)).containsExactly("2024-01-02=1.00", "2024-02-01=2.00");
    }

    @Test
    void januaryFirst1900IsAcceptedAndStoredAsTheDayBefore() throws Exception {
        long home = addItem("Home", false);

        value(home, "1900-01-01", "5");

        assertThat(valuesOf(home)).containsExactly("1899-12-31=5.00");
    }

    @Test
    void ac8_todayCountsAndTomorrowsAccountEventDoesNot() throws Exception {
        LocalDate today = LocalDate.now();
        long bank = account("Bank", "1000.00", "2020-01-01");
        accountDeposit(bank, "999.00", today.plusDays(1).toString());
        long home = addItem("Home", false);
        value(home, today.toString(), "50");

        JsonNode r = report(today.getYear());

        assertThat(at(r, "netWorth.endDate").asString()).isEqualTo(today.toString());
        money(r, "netWorth.savings.end", "1000");
        money(netWorthRow(r, "Home"), "end", "50");
        money(r, "netWorth.end", "1050");
        assertThat(netWorthList().get("today").asString()).isEqualTo(today.toString());
    }

    // ---- amounts ----

    @Test
    void amountsAtTheLimitsAreKeptToTheCent() throws Exception {
        long home = addItem("Home", false);
        long loan = addItem("Loan", true);

        save(entry(home, "2024-01-01", "9999999999.99"), entry(loan, "2024-01-01", "0.01"),
                entry(home, "2024-06-01", "0"), entry(loan, "2024-06-01", "1234567.890"));

        assertThat(valuesOf(home)).containsExactly("2023-12-31=9999999999.99", "2024-06-01=0.00");
        assertThat(valuesOf(loan)).containsExactly("2023-12-31=0.01", "2024-06-01=1234567.89");
        totals(report(2024), "9999999999.98", "-1234567.89", "-10001234567.87");
    }

    @Test
    void savingAnswersAsTheGetDoes() throws Exception {
        long home = addItem("Home", false);

        JsonNode saved = save(entry(home, "2024-03-01", "5"));

        assertThat(saved).isEqualTo(netWorthList());
        assertThat(saved.get("today").asString()).isEqualTo(LocalDate.now().toString());
    }

    // ---- suggestions ----

    @Test
    void ac28_externalAccountsWithoutAnItemAreSuggestedByName() throws Exception {
        external(account("Zeta IRA", "1.00", "2020-01-01"), true);
        external(account("401k", "1.00", "2020-01-01"), true);
        external(account("529", "1.00", "2020-01-01"), true);
        account("Plain", "1.00", "2020-01-01");
        long gone = account("Old IRA", "1.00", "2020-01-01");
        external(gone, true);
        removeAccount(gone);

        assertThat(suggestions()).containsExactly("401k", "529", "Zeta IRA");

        addItem("  401K ", false);
        addItem("zeta ira", true);
        assertThat(suggestions()).containsExactly("529");
    }

    private List<String> suggestions() throws Exception {
        List<String> names = new ArrayList<>();
        netWorthList().get("suggestions").forEach(n -> names.add(n.asString()));
        return names;
    }

    // ---- External accounts ----

    @Test
    void ac9_switchingExternalChangesEveryYearAndSwitchingBackRestoresThem() throws Exception {
        FixtureN n = fixtureN();
        List<JsonNode> before = new ArrayList<>();
        for (int year = 2023; year <= 2025; year++) {
            before.add(report(year));
        }

        external(n.accounts().k401(), false);

        JsonNode r = report(2024);
        savings(r, "95000", "98200", "3200");
        totals(r, "360000", "387200", "27200");
        addsUp(r);
        savings(report(2023), "95000", "95000", "0");
        totals(report(2023), null, "360000", null);
        savings(report(2025), "98200", "98200", "0");
        totals(report(2025), "387200", "387200", "0");
        assertThat(report(2024)).as("also after reloading").isEqualTo(r);

        external(n.accounts().k401(), true);
        for (int year = 2023; year <= 2025; year++) {
            assertThat(report(year)).as("year %s", year).isEqualTo(before.get(year - 2023));
        }
    }

    @Test
    void ac10_switchingExternalChangesOnlyNetWorth() throws Exception {
        FixtureE e = fixtureE();
        JsonNode before = report(2024);

        external(e.account(), true);
        JsonNode after = report(2024);

        // a past year whose only account is External, with no values, has nothing left to show
        isNull(after, "netWorth");
        // part 2: "Not in a fund" comes from the savings row, so it goes with it, and nothing else may change
        money(before, "savingsGoals.notInFund.start", "40000");
        money(before, "savingsGoals.notInFund.end", "23300");
        isNull(after, "savingsGoals.notInFund");
        var withoutBefore = before.deepCopy();
        var withoutAfter = after.deepCopy();
        for (var copy : List.of(withoutBefore, withoutAfter)) {
            ((tools.jackson.databind.node.ObjectNode) copy).remove("netWorth");
            ((tools.jackson.databind.node.ObjectNode) copy.get("savingsGoals")).remove("notInFund");
        }
        assertThat(withoutAfter).isEqualTo(withoutBefore);
        money(after, "totalSaved", "10000");
        money(after, "needsLink.amount", "2000");
        money(after, "emergencyFund.balance", "22000");
    }

    @Test
    void anExternalAccountsWholeHistoryIsLeftOut_alsoFromEarlierYears() throws Exception {
        long bank = account("Bank", "100.00", "2020-01-01");
        long ira = account("IRA", "1000.00", "2020-03-01");
        accountDeposit(ira, "300.00", "2021-06-01");
        accountWithdrawal(ira, "50.00", "2023-06-01");
        accountDeposit(ira, "7.00", LocalDate.now().plusDays(1).toString());
        accountDeposit(bank, "1.00", "2022-06-01");

        savings(report(2021), "1100", "1400", "300");
        savings(report(2023), "1401", "1351", "-50");

        external(ira, true);

        savings(report(2020), "100", "100", "0");
        savings(report(2021), "100", "100", "0");
        savings(report(2022), "100", "101", "1");
        savings(report(2023), "101", "101", "0");
        savings(report(thisYear()), "101", "101", "0");
        // the only event up to 2019 does not exist, External or not
        isNull(report(2019), "netWorth");
    }

    @Test
    void aPastYearWhoseOnlyEventsAreOnAnExternalAccountHasNoCard() throws Exception {
        account("Bank", "100.00", "2025-01-01");
        long ira = account("IRA", "1000.00", "2020-03-01");

        savings(report(2021), "1100", "1100", "0");

        external(ira, true);
        isNull(report(2021), "netWorth");
    }

    // ---- savings balance: the cases the old balance covered ----

    @Test
    void backDatedEditedAndDeletedEventsAreFollowed_andYearsStayContinuous() throws Exception {
        long bank = account("Bank", "1000.00", "2023-06-01");
        long event = accountDeposit(bank, "200.00", "2024-03-03");
        accountDeposit(bank, "30.00", "2022-05-05");
        accountWithdrawal(bank, "10.00", "2025-01-01");

        savings(report(2022), "1000", "1030", "30");
        savings(report(2023), "1030", "1030", "0");
        savings(report(2024), "1030", "1230", "200");
        savings(report(2025), "1230", "1220", "-10");

        // moved to another year
        call(put("/api/savings/accounts/events/" + event), "{\"amount\":250.00,\"eventDate\":\"2023-12-31\"}");
        savings(report(2023), "1030", "1280", "250");
        savings(report(2024), "1280", "1280", "0");

        // December 31 and January 1 are on the two sides of a year boundary
        call(put("/api/savings/accounts/events/" + event), "{\"amount\":250.00,\"eventDate\":\"2024-01-01\"}");
        savings(report(2023), "1030", "1030", "0");
        savings(report(2024), "1030", "1280", "250");

        call(delete("/api/savings/accounts/events/" + event), null);
        savings(report(2024), "1030", "1030", "0");
        savings(report(2025), "1030", "1020", "-10");
    }

    @Test
    void aDeletedOpeningEntryIsNotAssumedAnyMore() throws Exception {
        long bank = account("Bank", "1000.00", "2024-03-01");
        JsonNode events = call(get("/api/savings/accounts/" + bank + "/events"), null);
        call(delete("/api/savings/accounts/events/" + events.get(0).get("id").asLong()), null);
        accountDeposit(bank, "1000.00", "2024-04-01");

        savings(report(2024), "0", "1000", "1000");
    }

    @Test
    void aLaterDepositNamedInitialBalanceIsAChange() throws Exception {
        long bank = account("Bank", "0.00", "2024-01-01");
        accountDeposit(bank, "5.00", "2024-02-01");
        call(post("/api/savings/accounts/" + bank + "/deposit"),
                "{\"amount\":70.00,\"eventDate\":\"2024-05-01\",\"note\":\"Initial balance\"}");

        savings(report(2024), "0", "75", "75");
    }

    // ---- the removed field ----

    @Test
    void theOldSavingsBalanceFieldAndItsPartsAreGone() throws Exception {
        fixtureN();

        JsonNode r = report(2024);

        assertThat(r.has("savingsBalance")).isFalse();
        for (String field : new String[] {"linkedChange", "otherChange", "assumedOpenings", "hasRemovedAccounts",
                "endDate"}) {
            assertThat(at(r, "netWorth.savings").has(field)).as(field).isFalse();
        }
        assertThat(at(r, "netWorth.savings").size()).isEqualTo(3);
        assertThat(at(r, "netWorth").size()).isEqualTo(7);
        assertThat(netWorthRow(r, "Home").size()).isEqualTo(8);
    }
}
