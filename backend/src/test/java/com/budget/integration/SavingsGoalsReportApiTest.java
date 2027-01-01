package com.budget.integration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Savings by goal (AC-50 to AC-61). All figures are made up. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class SavingsGoalsReportApiTest extends NetWorthTestSupport {

    // ---- helpers ----

    private record G(Accounts accounts, long vacation, long school, long extra, long car,
                     long schoolDeposit, long moveOut) {}

    /** Fixture G: "Bank" as in fixture N, all events logged on the Savings tab. */
    private G fixtureG() throws Exception {
        Accounts accounts = fixtureAccounts();
        long vacation = fund("Vacation", null);
        long school = fund("School", null);
        long extra = fund("Extra", null);
        long car = fund("Car", null);

        fundDeposit(extra, "5000.00", "2023-12-31");
        fundDeposit(vacation, "10000.00", "2024-01-05");
        fundWithdrawal(vacation, "8000.00", "2024-07-01");
        long schoolDeposit = fundDeposit(school, "15000.00", "2024-01-01");
        fundWithdrawal(school, "12500.00", "2024-09-01");
        closeFund(school, "2024-12-01");
        long moveOut = move(extra, car, "3000.00", "2024-03-10");
        fundDeposit(car, "1000.00", "2024-04-01");
        fundWithdrawal(car, "500.00", "2024-05-01");
        return new G(accounts, vacation, school, extra, car, schoolDeposit, moveOut);
    }

    /** A move is dated today when it is made; its date is then edited. Returns the id of the "out" entry. */
    private long move(long from, long to, String amount, String date) throws Exception {
        long out = call(post("/api/savings/events/reallocate"),
                "{\"sourceFundId\":" + from + ",\"destinationFundId\":" + to + ",\"amount\":" + amount + "}")
                .get(0).get("id").asLong();
        editEvent(out, amount, date);
        return out;
    }

    private void editEvent(long id, String amount, String date) throws Exception {
        call(put("/api/savings/events/" + id), "{\"amount\":" + amount + ",\"eventDate\":\"" + date + "\"}");
    }

    private static List<String> goalNames(JsonNode report) {
        List<String> names = new ArrayList<>();
        for (JsonNode goal : at(report, "savingsGoals.goals")) {
            names.add(goal.get("name").asString());
        }
        return names;
    }

    private static JsonNode goal(JsonNode report, String name) {
        JsonNode goal = row(at(report, "savingsGoals.goals"), "name", name);
        assertThat(goal).as("goal %s", name).isNotNull();
        return goal;
    }

    /** start, deposits, movedIn, movedOut, setAside, used, released, left */
    private static void figures(JsonNode report, String name, String... expected) {
        JsonNode goal = goal(report, name);
        String[] fields = {"start", "deposits", "movedIn", "movedOut", "setAside", "used", "released", "left"};
        for (int i = 0; i < fields.length; i++) {
            assertThat(dec(goal, fields[i])).as("%s %s", name, fields[i]).isEqualByComparingTo(expected[i]);
        }
    }

    private static void notInFund(JsonNode report, String start, String end) {
        money(report, "savingsGoals.notInFund.start", start);
        money(report, "savingsGoals.notInFund.end", end);
    }

    /** AC-52: every row adds up, and goals plus "Not in a fund" is the net worth savings row on both dates. */
    private static void goalsAddUp(JsonNode report) {
        BigDecimal start = BigDecimal.ZERO;
        BigDecimal left = BigDecimal.ZERO;
        for (JsonNode g : at(report, "savingsGoals.goals")) {
            assertThat(dec(g, "setAside")).as("set aside %s", g)
                    .isEqualByComparingTo(dec(g, "deposits").add(dec(g, "movedIn")).subtract(dec(g, "movedOut")));
            assertThat(dec(g, "start").add(dec(g, "setAside")).subtract(dec(g, "used")).subtract(dec(g, "released")))
                    .as("row %s", g).isEqualByComparingTo(dec(g, "left"));
            start = start.add(dec(g, "start"));
            left = left.add(dec(g, "left"));
        }
        assertThat(start.add(dec(report, "savingsGoals.notInFund.start")))
                .isEqualByComparingTo(dec(report, "netWorth.savings.start"));
        assertThat(left.add(dec(report, "savingsGoals.notInFund.end")))
                .isEqualByComparingTo(dec(report, "netWorth.savings.end"));
    }

    // ---- fixture G ----

    @Test
    void ac50_ac52_fixtureG_everyFigureToTheCent() throws Exception {
        G g = fixtureG();

        JsonNode r = report(2024);

        assertThat(goalNames(r)).containsExactly("Car", "Extra", "Vacation", "School");
        figures(r, "Car", "0", "1000", "3000", "0", "4000", "500", "0", "3500");
        figures(r, "Extra", "5000", "0", "0", "3000", "-3000", "0", "0", "2000");
        figures(r, "Vacation", "0", "10000", "0", "0", "10000", "8000", "0", "2000");
        figures(r, "School", "0", "15000", "0", "0", "15000", "12500", "2500", "0");
        assertThat(goal(r, "School").get("closed").asBoolean()).isTrue();
        assertThat(goal(r, "Car").get("closed").asBoolean()).isFalse();
        assertThat(goal(r, "Car").get("deleted").asBoolean()).isFalse();
        assertThat(goal(r, "Car").get("fundId").asLong()).isEqualTo(g.car());
        assertThat(goal(r, "Car").size()).as("the fields of the spec's example").isEqualTo(12);
        notInFund(r, "85000", "84500");
        money(r, "netWorth.savings.start", "90000");
        money(r, "netWorth.savings.end", "92000");
        goalsAddUp(r);
    }

    @Test
    void ac52_ac53_theYearsAroundFixtureG() throws Exception {
        fixtureG();

        JsonNode before = report(2023);
        assertThat(goalNames(before)).containsExactly("Extra");
        figures(before, "Extra", "0", "5000", "0", "0", "5000", "0", "0", "5000");
        notInFund(before, "90000", "85000");
        goalsAddUp(before);

        for (int year : new int[] {2025, thisYear()}) {
            JsonNode after = report(year);
            assertThat(goalNames(after)).containsExactly("Car", "Extra", "Vacation");
            figures(after, "Car", "3500", "0", "0", "0", "0", "0", "0", "3500");
            figures(after, "Extra", "2000", "0", "0", "0", "0", "0", "0", "2000");
            figures(after, "Vacation", "2000", "0", "0", "0", "0", "0", "0", "2000");
            notInFund(after, "84500", "84500");
            goalsAddUp(after);
        }

        // before anything happened there is neither a card nor a goal
        JsonNode earlier = report(2022);
        isNull(earlier, "netWorth");
        isNull(earlier, "savingsGoals");
        isNull(report(thisYear() + 1), "savingsGoals");
    }

    @Test
    void ac52_theLastLineFollowsExternalSwitchesAndAccountEntries() throws Exception {
        G g = fixtureG();

        external(g.accounts().k401(), false);
        JsonNode r = report(2024);
        notInFund(r, "90000", "90700");
        goalsAddUp(r);
        goalsAddUp(report(2023));
        goalsAddUp(report(2025));

        external(g.accounts().bank(), true);
        r = report(2024);
        money(r, "netWorth.savings.end", "6200");
        notInFund(r, "0", "-1300");
        goalsAddUp(r);
        goalsAddUp(report(2025));

        external(g.accounts().bank(), false);
        accountDeposit(g.accounts().bank(), "123.45", "2024-08-08");
        r = report(2024);
        notInFund(r, "90000", "90823.45");
        figures(r, "Car", "0", "1000", "3000", "0", "4000", "500", "0", "3500");
        goalsAddUp(r);
        goalsAddUp(report(2023));
        goalsAddUp(report(2025));

        removeAccount(g.accounts().k401());
        r = report(2024);
        notInFund(r, "85000", "84623.45");
        goalsAddUp(r);
    }

    // ---- dates ----

    @Test
    void ac54_januaryFirstIsSetAside_andDecember31IsJan1Money() throws Exception {
        G g = fixtureG();
        figures(report(2024), "School", "0", "15000", "0", "0", "15000", "12500", "2500", "0");

        editEvent(g.schoolDeposit(), "15000.00", "2023-12-31");

        JsonNode r = report(2024);
        figures(r, "School", "15000", "0", "0", "0", "0", "12500", "2500", "0");
        notInFund(r, "70000", "84500");
        goalsAddUp(r);
        figures(report(2023), "School", "0", "15000", "0", "0", "15000", "0", "0", "15000");
    }

    @Test
    void eventsOnTheEndDateCount_andLaterOnesAreUndone() throws Exception {
        account("Bank", "10000.00", "2020-01-01");
        long pot = fund("Pot", null);
        long other = fund("Other", null);
        fundDeposit(pot, "1000.00", "2024-12-31");
        fundDeposit(pot, "200.00", "2025-01-01");
        fundWithdrawal(pot, "50.00", "2025-03-01");
        move(pot, other, "300.00", "2025-04-01");
        move(other, pot, "40.00", "2025-05-01");
        closeFund(pot, "2025-06-01");

        JsonNode r = report(2024);
        figures(r, "Pot", "0", "1000", "0", "0", "1000", "0", "0", "1000");
        assertThat(goal(r, "Pot").get("closed").asBoolean()).isFalse();
        assertThat(goalNames(r)).containsExactly("Pot");
        notInFund(r, "10000", "9000");
        goalsAddUp(r);

        JsonNode next = report(2025);
        figures(next, "Pot", "1000", "200", "40", "300", "-60", "50", "890", "0");
        figures(next, "Other", "0", "0", "300", "40", "260", "0", "0", "260");
        assertThat(goal(next, "Pot").get("closed").asBoolean()).isTrue();
        goalsAddUp(next);
    }

    @Test
    void currentYear_anEntryDatedTomorrowIsNotInLeft() throws Exception {
        account("Bank", "10000.00", "2020-01-01");
        long pot = fund("Pot", null);
        fundDeposit(pot, "100.00", LocalDate.now().toString());
        fundDeposit(pot, "7.00", LocalDate.now().plusDays(1).toString());

        JsonNode r = report(thisYear());

        figures(r, "Pot", "0", "100", "0", "0", "100", "0", "0", "100");
        goalsAddUp(r);
    }

    @Test
    void backDatedEditedAndDeletedEntriesAreFollowed() throws Exception {
        account("Bank", "10000.00", "2020-01-01");
        long a = fund("A", null);
        long b = fund("B", null);
        fundDeposit(a, "500.00", "2025-05-05");
        long early = fundDeposit(a, "80.00", "2024-02-02");
        long out = move(a, b, "100.00", "2024-03-03");
        figures(report(2024), "A", "0", "80", "0", "100", "-20", "0", "0", "-20");
        goalsAddUp(report(2024));

        // the move goes to another year, then changes its amount, then goes away: both ends follow
        editEvent(out, "150.00", "2025-07-07");
        figures(report(2024), "A", "0", "80", "0", "0", "80", "0", "0", "80");
        figures(report(2025), "A", "80", "500", "0", "150", "350", "0", "0", "430");
        figures(report(2025), "B", "0", "0", "150", "0", "150", "0", "0", "150");
        assertThat(goalNames(report(2024))).containsExactly("A");

        call(delete("/api/savings/events/" + out), null);
        figures(report(2025), "A", "80", "500", "0", "0", "500", "0", "0", "580");
        assertThat(goalNames(report(2025))).containsExactly("A");

        call(delete("/api/savings/events/" + early), null);
        figures(report(2025), "A", "0", "500", "0", "0", "500", "0", "0", "500");
        isNull(report(2024), "savingsGoals");
        goalsAddUp(report(2025));
    }

    // ---- closing ----

    @Test
    void ac57_aFundClosedInALaterYearIsNotClosedYet() throws Exception {
        account("Bank", "10000.00", "2020-01-01");
        long pot = fund("Pot", null);
        fundDeposit(pot, "400.00", "2024-02-02");
        closeFund(pot, "2025-02-02");

        JsonNode r = report(2024);
        figures(r, "Pot", "0", "400", "0", "0", "400", "0", "0", "400");
        assertThat(goal(r, "Pot").get("closed").asBoolean()).isFalse();

        JsonNode next = report(2025);
        figures(next, "Pot", "400", "0", "0", "0", "0", "0", "400", "0");
        assertThat(goal(next, "Pot").get("closed").asBoolean()).isTrue();
        isNull(report(thisYear()), "savingsGoals");
    }

    @Test
    void aFundClosedOnDecember31IsClosedInThatYear() throws Exception {
        account("Bank", "10000.00", "2020-01-01");
        long pot = fund("Pot", null);
        fundDeposit(pot, "400.00", "2024-02-02");
        closeFund(pot, "2024-12-31");

        JsonNode r = report(2024);

        assertThat(goal(r, "Pot").get("closed").asBoolean()).isTrue();
        figures(r, "Pot", "0", "400", "0", "0", "400", "0", "400", "0");
    }

    @Test
    void moneyLinkedToAFundAfterItWasClosedShowsAsLeft() throws Exception {
        account("Bank", "10000.00", "2020-01-01");
        long pot = fund("Pot", null);
        long open = fund("Open", null);
        fundDeposit(pot, "400.00", "2024-02-02");
        fundDeposit(open, "1.00", "2024-02-02");
        closeFund(pot, "2024-12-01");
        linkFund(expense("2024-11-05", "Savings/Pot", "75.00"), pot, "DEPOSIT_ALLOCATED");

        JsonNode r = report(2024);

        figures(r, "Pot", "0", "475", "0", "0", "475", "0", "400", "75");
        assertThat(goal(r, "Pot").get("closed").asBoolean()).isTrue();
        // closed goals come last, also with more left than an open one
        assertThat(goalNames(r)).containsExactly("Open", "Pot");
        notInFund(r, "10000", "9924");
        goalsAddUp(r);
    }

    // ---- event types, deleted funds, Unassigned ----

    @Test
    void ac58_everyEventTypeInOneFund() throws Exception {
        account("Bank", "10000.00", "2020-01-01");
        String today = LocalDate.now().toString();
        String newYear = thisYear() + "-01-01";
        long trip = call(post("/api/savings/funds"), "{\"name\":\"Trip\",\"goalType\":\"SPEND_DOWN\","
                + "\"targetAmount\":3000,\"payoutDate\":\"" + today + "\",\"payoutAmount\":500}").get("id").asLong();
        long other = fund("Other", null);
        fundDeposit(trip, "900.00", (thisYear() - 1) + "-12-31");
        fundDeposit(trip, "2000.00", newYear);
        fundDeposit(other, "300.00", newYear);
        reallocate(other, trip, "120.00");
        reallocate(trip, other, "45.00");
        fundWithdrawal(trip, "200.00", today);
        call(post("/api/savings/events/payout/" + trip), null);
        closeFund(trip, today);

        JsonNode r = report(thisYear());

        figures(r, "Trip", "900", "2000", "120", "45", "2075", "700", "2275", "0");
        figures(r, "Other", "0", "300", "45", "120", "225", "0", "0", "225");
        assertThat(goal(r, "Trip").get("closed").asBoolean()).isTrue();
        goalsAddUp(r);
    }

    @Test
    void ac56_aDeletedFundKeepsItsYears() throws Exception {
        account("Bank", "10000.00", "2020-01-01");
        long gone = fund("Gone", null);
        fundDeposit(gone, "1000.00", "2024-02-02");
        fundWithdrawal(gone, "1000.00", "2024-03-03");
        fund("Never used", null);
        call(delete("/api/savings/funds/" + gone), null);

        JsonNode r = report(2024);

        assertThat(goalNames(r)).containsExactly("Gone");
        figures(r, "Gone", "0", "1000", "0", "0", "1000", "1000", "0", "0");
        assertThat(goal(r, "Gone").get("deleted").asBoolean()).isTrue();
        assertThat(goal(r, "Gone").get("closed").asBoolean()).isFalse();
        goalsAddUp(r);
        isNull(report(2025), "savingsGoals");
    }

    @Test
    void ac59_movesFromAndToUnassigned() throws Exception {
        account("Bank", "10000.00", "2020-01-01");
        long vacation = fund("Vacation", null);
        fundDeposit(vacation, "10.00", "2024-01-05");
        long unassigned = call(post("/api/savings/events/deposit"), "{\"amount\":3000.00,\"eventDate\":\"2024-02-02\"}")
                .get("fundId").asLong();

        JsonNode before = report(2024);
        assertThat(goalNames(before)).containsExactly("Vacation");
        notInFund(before, "10000", "9990");

        move(unassigned, vacation, "3000.00", "2024-03-03");

        JsonNode after = report(2024);
        assertThat(goalNames(after)).containsExactly("Vacation");
        figures(after, "Vacation", "0", "10", "3000", "0", "3010", "0", "0", "3010");
        notInFund(after, "10000", "6990");
        goalsAddUp(after);

        move(vacation, unassigned, "500.00", "2024-04-04");
        JsonNode back = report(2024);
        figures(back, "Vacation", "0", "10", "3000", "500", "2510", "0", "0", "2510");
        notInFund(back, "10000", "7490");
        goalsAddUp(back);
    }

    // ---- "Not in a fund" and missing parts ----

    @Test
    void ac60_goalsAboveTheCountedAccountsMakeNotInFundNegative() throws Exception {
        long small = account("Small", "100.00", "2020-01-01");
        long big = account("Big", "1000.00", "2020-01-01");
        long pot = fund("Pot", null);
        fundDeposit(pot, "600.00", "2024-02-02");
        external(big, true);

        JsonNode r = report(2024);

        notInFund(r, "100", "-500");
        goalsAddUp(r);
        assertThat(small).isPositive();
    }

    @Test
    void ac61_withoutACountedAccountTheGoalsStandAlone_andWithoutGoalsThereIsNothing() throws Exception {
        long bank = account("Bank", "1000.00", "2020-01-01");
        isNull(report(2024), "savingsGoals");
        long pot = fund("Pot", null);
        fund("Empty", null);
        isNull(report(2024), "savingsGoals");
        fundDeposit(pot, "600.00", "2024-02-02");
        external(bank, true);

        for (int year : new int[] {2024, thisYear()}) {
            JsonNode r = report(year);
            assertThat(goalNames(r)).containsExactly("Pot");
            isNull(r, "savingsGoals.notInFund");
        }
    }

    @Test
    void goalsAreOrderedByLeftThenName_closedLast() throws Exception {
        account("Bank", "10000.00", "2020-01-01");
        for (String[] f : new String[][] {{"beta", "50"}, {"Alpha", "50"}, {"gamma", "70"}, {"Zed", "900"},
                {"delta", "1"}}) {
            long id = fund(f[0], null);
            fundDeposit(id, f[1], "2024-02-02");
            if (f[0].equals("Zed")) {
                closeFund(id, "2024-03-03");
            }
        }

        assertThat(goalNames(report(2024))).containsExactly("gamma", "Alpha", "beta", "delta", "Zed");
    }

    @Test
    void centsAreNotRounded() throws Exception {
        account("Bank", "100.03", "2020-01-01");
        long pot = fund("Pot", null);
        fundDeposit(pot, "0.10", "2023-02-02");
        fundDeposit(pot, "0.20", "2024-02-02");
        fundWithdrawal(pot, "0.01", "2024-02-03");

        JsonNode r = report(2024);

        figures(r, "Pot", "0.10", "0.20", "0", "0", "0.20", "0.01", "0", "0.29");
        notInFund(r, "99.93", "99.74");
        goalsAddUp(r);
    }

    @Test
    void theSavingsTabStillShowsTheSameFunds() throws Exception {
        G g = fixtureG();
        report(2024);

        JsonNode school = call(get("/api/savings/funds/" + g.school()), null);

        money(school, "balance", "0");
        money(school, "totalSaved", "15000");
    }
}
