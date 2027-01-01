package com.budget.integration;

import com.budget.repository.NetWorthItemRepository;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Builds net worth data through the app's own endpoints. All figures are made up. */
abstract class NetWorthTestSupport extends YearReportTestSupport {

    @Autowired private NetWorthItemRepository netWorthItemRepository;

    @BeforeEach
    void startWithoutNetWorth() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            netWorthItemRepository.deleteAll();
            flush();
        }
    }

    protected long addItem(String name, boolean owed) throws Exception {
        return call(post("/api/net-worth/items"), "{\"name\":\"" + name + "\",\"owed\":" + owed + "}")
                .get("id").asLong();
    }

    protected static String entry(long itemId, String date, String amount) {
        return "{\"itemId\":" + itemId + ",\"date\":\"" + date + "\",\"amount\":" + amount + "}";
    }

    protected JsonNode save(String... entries) throws Exception {
        return call(put("/api/net-worth/values"), "{\"values\":[" + String.join(",", entries) + "]}");
    }

    protected void value(long itemId, String date, String amount) throws Exception {
        save(entry(itemId, date, amount));
    }

    protected JsonNode netWorthList() throws Exception {
        return call(get("/api/net-worth"), null);
    }

    /** The item's values as "date=amount", oldest first. */
    protected List<String> valuesOf(long itemId) throws Exception {
        for (JsonNode item : netWorthList().get("items")) {
            if (item.get("id").asLong() == itemId) {
                List<String> values = new ArrayList<>();
                for (JsonNode v : item.get("values")) {
                    values.add(v.get("date").asString() + "=" + v.get("amount").decimalValue().setScale(2).toPlainString());
                }
                return values;
            }
        }
        throw new AssertionError("no item " + itemId);
    }

    protected record Accounts(long bank, long k401) {}

    /** "Bank" and the External "401k" of fixture N. */
    protected Accounts fixtureAccounts() throws Exception {
        long bank = account("Bank", "90000.00", "2023-12-31");
        accountDeposit(bank, "2000.00", "2024-05-01");
        long k401 = account("401k", "5000.00", "2024-02-01");
        accountDeposit(k401, "1200.00", "2024-06-01");
        external(k401, true);
        return new Accounts(bank, k401);
    }

    protected void external(long accountId, boolean external) throws Exception {
        call(put("/api/savings/accounts/" + accountId), "{\"isExternal\":" + external + "}");
    }

    protected record FixtureN(Accounts accounts, long home, long cars, long retirement, long mortgage, long loan) {}

    protected FixtureN fixtureN() throws Exception {
        Accounts accounts = fixtureAccounts();
        long home = addItem("Home", false);
        long cars = addItem("Cars", false);
        long retirement = addItem("Retirement", false);
        long mortgage = addItem("Mortgage", true);
        long loan = addItem("Student loan", true);
        save(entry(home, "2024-01-01", "400000"), entry(cars, "2024-01-01", "20000"),
                entry(retirement, "2024-01-01", "150000"), entry(mortgage, "2024-01-01", "280000"),
                entry(loan, "2024-01-01", "25000"), entry(home, "2024-12-31", "400000"),
                entry(cars, "2024-12-31", "17000"), entry(retirement, "2024-12-31", "168000"),
                entry(mortgage, "2024-12-31", "271000"));
        return new FixtureN(accounts, home, cars, retirement, mortgage, loan);
    }

    protected static JsonNode netWorthRow(JsonNode report, String name) {
        return row(at(report, "netWorth.items"), "name", name);
    }

    protected static List<String> rowNames(JsonNode report) {
        List<String> names = new ArrayList<>();
        for (JsonNode r : at(report, "netWorth.items")) {
            names.add(r.get("name").asString());
        }
        return names;
    }

    protected static void totals(JsonNode report, String start, String end, String change) {
        if (start == null) {
            isNull(report, "netWorth.start");
        } else {
            money(report, "netWorth.start", start);
        }
        if (end == null) {
            isNull(report, "netWorth.end");
        } else {
            money(report, "netWorth.end", end);
        }
        if (change == null) {
            isNull(report, "netWorth.change");
        } else {
            money(report, "netWorth.change", change);
        }
    }

    protected static void savings(JsonNode report, String start, String end, String change) {
        money(report, "netWorth.savings.start", start);
        money(report, "netWorth.savings.end", end);
        money(report, "netWorth.savings.change", change);
    }

    /** Every row and every total adds up, on both dates. */
    protected static void addsUp(JsonNode report) {
        JsonNode netWorth = at(report, "netWorth");
        if (netWorth.get("start").isNull()) {
            return;
        }
        JsonNode savings = netWorth.get("savings");
        var start = savings.isNull() ? java.math.BigDecimal.ZERO : dec(savings, "start");
        var end = savings.isNull() ? java.math.BigDecimal.ZERO : dec(savings, "end");
        var change = savings.isNull() ? java.math.BigDecimal.ZERO : dec(savings, "change");
        for (JsonNode r : netWorth.get("items")) {
            if (r.get("end").isNull()) {
                continue;
            }
            boolean owed = r.get("owed").asBoolean();
            start = owed ? start.subtract(dec(r, "start")) : start.add(dec(r, "start"));
            end = owed ? end.subtract(dec(r, "end")) : end.add(dec(r, "end"));
            change = change.add(dec(r, "change"));
        }
        assertThat(dec(netWorth, "start")).isEqualByComparingTo(start);
        assertThat(dec(netWorth, "end")).isEqualByComparingTo(end);
        assertThat(dec(netWorth, "change")).isEqualByComparingTo(change)
                .isEqualByComparingTo(end.subtract(start));
    }

    protected static int thisYear() {
        return LocalDate.now().getYear();
    }
}
