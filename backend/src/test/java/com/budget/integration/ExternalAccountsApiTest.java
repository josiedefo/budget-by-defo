package com.budget.integration;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.budget.repository.SavingsAccountEventRepository;
import com.budget.repository.SavingsAccountRepository;
import com.budget.repository.SavingsEventRepository;
import com.budget.repository.SavingsFundRepository;
import com.budget.repository.TransactionRepository;
import com.budget.usage.UsageRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * External savings accounts (spec 2026-12-31-exclude-accounts-from-pool).
 *
 * <p>Deliberately not {@code @Transactional}: every request commits or rolls back as in production, so that
 * "creates no event and changes no balance" is checked against what was really stored. The database is private to
 * this class and emptied before each test.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:external-accounts;MODE=PostgreSQL;"
        + "DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;DEFAULT_NULL_ORDERING=HIGH;"
        + "NON_KEYWORDS=YEAR,MONTH,VALUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ExternalAccountsApiTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ACCOUNTS = "/api/savings/accounts";
    private static final String EVENTS = "/api/savings/events";

    @Autowired private MockMvc mvc;
    @Autowired private SavingsAccountEventRepository accountEvents;
    @Autowired private SavingsEventRepository fundEvents;
    @Autowired private SavingsFundRepository funds;
    @Autowired private SavingsAccountRepository accounts;
    @Autowired private TransactionRepository transactions;

    @BeforeEach
    void emptyDatabase() {
        accountEvents.deleteAll();
        fundEvents.deleteAll();
        funds.deleteAll();
        accounts.deleteAll();
        transactions.deleteAll();
    }

    // ---- helpers ----

    private record Reply(int status, String body) {
        JsonNode json() {
            return JSON.readTree(body);
        }

        String message() {
            return json().get("message").asString();
        }
    }

    private Reply send(String method, String path, String body) throws Exception {
        MockHttpServletRequestBuilder builder = request(HttpMethod.valueOf(method), path);
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        MvcResult result = mvc.perform(builder).andReturn();
        return new Reply(result.getResponse().getStatus(), result.getResponse().getContentAsString());
    }

    private JsonNode ok(String method, String path, String body) throws Exception {
        Reply reply = send(method, path, body);
        assertThat(reply.status()).as("%s %s %s -> %s", method, path, body, reply.body()).isBetween(200, 299);
        return reply.body().isBlank() ? null : reply.json();
    }

    private long account(String name, String balance) throws Exception {
        return ok("POST", ACCOUNTS, "{\"name\":\"" + name + "\",\"balance\":" + balance
                + ",\"asOfDate\":\"2021-01-01\"}").get("id").asLong();
    }

    private void external(long accountId, boolean value) throws Exception {
        ok("PUT", ACCOUNTS + "/" + accountId, "{\"isExternal\":" + value + "}");
    }

    private JsonNode getAccount(long id) throws Exception {
        return ok("GET", ACCOUNTS + "/" + id, null);
    }

    private String accountBalance(long id) throws Exception {
        return getAccount(id).get("balance").decimalValue().setScale(2).toPlainString();
    }

    private long fund(String name) throws Exception {
        return ok("POST", "/api/savings/funds", "{\"name\":\"" + name + "\",\"goalType\":\"NO_GOAL\"}")
                .get("id").asLong();
    }

    private String fundBalance(long id) throws Exception {
        return ok("GET", "/api/savings/funds/" + id, null).get("balance").decimalValue().setScale(2)
                .toPlainString();
    }

    private Reply tryDeposit(Long fundId, String amount) throws Exception {
        String target = fundId == null ? "" : "\"targetFundId\":" + fundId + ",";
        return send("POST", EVENTS + "/deposit", "{" + target + "\"amount\":" + amount
                + ",\"eventDate\":\"2021-02-01\"}");
    }

    private long deposit(Long fundId, String amount) throws Exception {
        Reply reply = tryDeposit(fundId, amount);
        assertThat(reply.status()).as(reply.body()).isEqualTo(200);
        return reply.json().get("id").asLong();
    }

    private String pool() throws Exception {
        return ok("GET", ACCOUNTS + "/pool-balance", null).get("totalPoolBalance").decimalValue()
                .setScale(2).toPlainString();
    }

    private String summaryPool() throws Exception {
        return ok("GET", "/api/savings/funds/summary", null).get("totalPool").decimalValue()
                .setScale(2).toPlainString();
    }

    private long transaction(String amount) throws Exception {
        return ok("POST", "/api/transactions", "{\"type\":\"EXPENSE\",\"transactionDate\":\"2021-03-05\","
                + "\"merchant\":\"Shop\",\"amount\":" + amount + "}").get("id").asLong();
    }

    private Reply linkAccount(long accountId, long txId, String type) throws Exception {
        return send("POST", ACCOUNTS + "/" + accountId + "/link-transaction",
                "{\"transactionId\":" + txId + ",\"eventType\":\"" + type + "\"}");
    }

    private Reply linkFund(long fundId, long txId, String type) throws Exception {
        return send("POST", EVENTS + "/link-transaction",
                "{\"transactionId\":" + txId + ",\"fundId\":" + fundId + ",\"eventType\":\"" + type + "\"}");
    }

    /** A budget month with one item, and transactions on it; both bulk endpoints can then select them. */
    private record Batch(long itemId, List<Long> ids) {
        long id(int i) {
            return ids.get(i);
        }
    }

    private Batch batch(int count, String amount) throws Exception {
        JsonNode budget = ok("GET", "/api/budgets/2021/3", null);
        JsonNode section = null;
        for (JsonNode s : budget.get("sections")) {
            if (!s.get("isIncome").asBoolean() && s.get("items").size() > 0) {
                section = s;
                break;
            }
        }
        assertThat(section).isNotNull();
        long sectionId = section.get("id").asLong();
        long itemId = section.get("items").get(0).get("id").asLong();
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            ids.add(ok("POST", "/api/transactions", "{\"type\":\"EXPENSE\",\"transactionDate\":\"2021-03-1" + i
                    + "\",\"merchant\":\"T" + i + "\",\"amount\":" + amount + ",\"sectionId\":" + sectionId
                    + ",\"budgetItemId\":" + itemId + "}").get("id").asLong());
        }
        return new Batch(itemId, ids);
    }

    private static final String RANGE = "\"startDate\":\"2021-03-01\",\"endDate\":\"2021-03-31\"";

    private static String idList(Batch batch) {
        return batch.ids().stream().map(String::valueOf).collect(Collectors.joining(",", "[", "]"));
    }

    private Reply bulkAccount(String endpoint, long accountId, Batch batch, String type) throws Exception {
        String selection = endpoint.equals("bulk-link-budget-item")
                ? "\"budgetItemId\":" + batch.itemId() + "," + RANGE
                : "\"transactionIds\":" + idList(batch);
        return send("POST", ACCOUNTS + "/" + accountId + "/" + endpoint,
                "{" + selection + ",\"eventType\":\"" + type + "\"}");
    }

    private Reply bulkFund(String endpoint, long fundId, Batch batch, String type) throws Exception {
        String selection = endpoint.equals("bulk-link-budget-item")
                ? "\"budgetItemId\":" + batch.itemId() + "," + RANGE
                : "\"transactionIds\":" + idList(batch);
        return send("POST", EVENTS + "/" + endpoint,
                "{" + selection + ",\"fundId\":" + fundId + ",\"eventType\":\"" + type + "\"}");
    }

    private long unassignedId() throws Exception {
        for (JsonNode f : ok("GET", "/api/savings/funds", null)) {
            if (f.get("isSystemFund").asBoolean()) {
                return f.get("id").asLong();
            }
        }
        throw new AssertionError("no Unassigned fund");
    }

    private record Standard(long savings, long k401, long college, long userFund) {
    }

    /** The spec's default figures: 30,000 + 80,000 + 5,000 in accounts, 21,500 + 500 Unassigned in funds. */
    private Standard standard() throws Exception {
        long savings = account("Savings", "30000.00");
        long k401 = account("401k", "80000.00");
        long college = account("529", "5000.00");
        long userFund = fund("Vacation");
        deposit(userFund, "21500.00");
        deposit(null, "500.00");
        return new Standard(savings, k401, college, userFund);
    }

    // ---- setting and totals ----

    @Test
    void ac3_externalAccountsLeaveThePoolAndTheSummary_ac4_andReturnWhenSwitchedBack() throws Exception {
        Standard s = standard();
        assertThat(pool()).isEqualTo("115000.00");
        assertThat(summaryPool()).isEqualTo("115000.00");

        external(s.k401(), true);
        external(s.college(), true);
        assertThat(pool()).isEqualTo("30000.00");
        assertThat(summaryPool()).isEqualTo("30000.00");
        assertThat(fundBalance(s.userFund())).isEqualTo("21500.00");
        assertThat(accountBalance(s.k401())).isEqualTo("80000.00");

        external(s.k401(), false);
        external(s.college(), false);
        assertThat(pool()).isEqualTo("115000.00");
        assertThat(summaryPool()).isEqualTo("115000.00");
    }

    @Test
    void ac3_logDepositCeilingLeavesOutExternalBalances() throws Exception {
        Standard s = standard();
        external(s.k401(), true);
        external(s.college(), true);

        assertThat(tryDeposit(null, "8000.01").status()).isEqualTo(400);
        assertThat(tryDeposit(null, "8000.00").status()).isEqualTo(200);
    }

    @Test
    void ac5_createExternalAccount() throws Exception {
        account("Savings", "100.00");
        JsonNode created = ok("POST", ACCOUNTS,
                "{\"name\":\"IRA\",\"balance\":1000,\"asOfDate\":\"2021-01-01\",\"isExternal\":true}");

        assertThat(created.get("isExternal").asBoolean()).isTrue();
        assertThat(pool()).isEqualTo("100.00");
        JsonNode history = ok("GET", ACCOUNTS + "/" + created.get("id").asLong() + "/events", null);
        assertThat(history.size()).isEqualTo(1);
        assertThat(history.get(0).get("eventType").asString()).isEqualTo("DEPOSIT");
        assertThat(history.get(0).get("note").asString()).isEqualTo("Initial balance");
        assertThat(history.get(0).get("amount").decimalValue()).isEqualByComparingTo("1000");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ",\"isExternal\":null", ",\"isExternal\":false"})
    void ac5_createWithoutTheFieldIsNotExternal(String field) throws Exception {
        JsonNode created = ok("POST", ACCOUNTS, "{\"name\":\"A\",\"balance\":10" + field + "}");
        assertThat(created.get("isExternal").isBoolean()).isTrue();
        assertThat(created.get("isExternal").asBoolean()).isFalse();
        assertThat(ok("GET", ACCOUNTS, null).get(0).get("isExternal").asBoolean()).isFalse();
        assertThat(pool()).isEqualTo("10.00");
    }

    @Test
    void ac6_updatingOnlyTheSettingLeavesTheRestAlone() throws Exception {
        long id = account("401k", "80000.00");
        JsonNode before = getAccount(id);
        int events = ok("GET", ACCOUNTS + "/" + id + "/events", null).size();

        JsonNode updated = ok("PUT", ACCOUNTS + "/" + id, "{\"isExternal\":true}");

        assertThat(updated.get("isExternal").asBoolean()).isTrue();
        JsonNode after = getAccount(id);
        assertThat(after.get("name").asString()).isEqualTo("401k");
        assertThat(after.get("balance").decimalValue()).isEqualByComparingTo(before.get("balance").decimalValue());
        assertThat(after.get("asOfDate").asString()).isEqualTo("2021-01-01");
        assertThat(ok("GET", ACCOUNTS + "/" + id + "/events", null).size()).isEqualTo(events);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"name\":\"Renamed\"}", "{\"name\":\"Renamed\",\"isExternal\":null}",
            "{\"balance\":90000}"})
    void ac6_updateWithoutTheFieldKeepsTheSetting(String body) throws Exception {
        long id = account("401k", "80000.00");
        external(id, true);

        ok("PUT", ACCOUNTS + "/" + id, body);

        assertThat(getAccount(id).get("isExternal").asBoolean()).isTrue();
        assertThat(pool()).isEqualTo("0.00");
    }

    @Test
    void ac8_deletedExternalAccountCountsNowhere() throws Exception {
        Standard s = standard();
        external(s.k401(), true);

        ok("DELETE", ACCOUNTS + "/" + s.k401(), null);

        assertThat(pool()).isEqualTo("35000.00");
        assertThat(summaryPool()).isEqualTo("35000.00");
        for (JsonNode a : ok("GET", ACCOUNTS, null)) {
            assertThat(a.get("id").asLong()).isNotEqualTo(s.k401());
            assertThat(a.get("isExternal").asBoolean()).isFalse();
        }
    }

    // ---- funds holding more than the pool ----

    private record Over(long accountB, long vacation, long car, long depositEvent) {
    }

    /** A 18,000 and B 5,000, funds 20,000, then B switched to External. */
    private Over overAllocated() throws Exception {
        account("A", "18000.00");
        long b = account("B", "5000.00");
        long vacation = fund("Vacation");
        long car = fund("Car");
        long depositEvent = deposit(vacation, "5000.00");
        deposit(car, "15000.00");
        external(b, true);
        return new Over(b, vacation, car, depositEvent);
    }

    @Test
    void ac10_switchIsAllowedWhenFundsThenExceedThePool() throws Exception {
        Over o = overAllocated();

        assertThat(getAccount(o.accountB()).get("isExternal").asBoolean()).isTrue();
        assertThat(pool()).isEqualTo("18000.00");
        assertThat(fundBalance(o.vacation())).isEqualTo("5000.00");
        assertThat(fundBalance(o.car())).isEqualTo("15000.00");
    }

    @Test
    void ac11_newDepositsAndLoweringADepositAreRefused() throws Exception {
        Over o = overAllocated();

        assertThat(tryDeposit(o.vacation(), "1").status()).isEqualTo(400);
        assertThat(tryDeposit(null, "1").status()).isEqualTo(400);
        assertThat(linkFund(o.vacation(), transaction("1.00"), "DEPOSIT_ALLOCATED").status()).isEqualTo(400);
        Batch batch = batch(2, "1.00");
        assertThat(bulkFund("bulk-link-transactions", o.vacation(), batch, "DEPOSIT_ALLOCATED").status())
                .isEqualTo(400);
        assertThat(bulkFund("bulk-link-budget-item", o.vacation(), batch, "DEPOSIT_ALLOCATED").status())
                .isEqualTo(400);
        Reply lower = send("PUT", EVENTS + "/" + o.depositEvent(), "{\"amount\":4000}");
        assertThat(lower.status()).as(lower.body()).isEqualTo(400);
        assertThat(fundBalance(o.vacation())).isEqualTo("5000.00");
    }

    @Test
    void ac12_withdrawReallocateAndCloseStillWork() throws Exception {
        Over o = overAllocated();

        ok("POST", EVENTS + "/withdrawal",
                "{\"fundId\":" + o.vacation() + ",\"amount\":100,\"eventDate\":\"2021-02-02\"}");
        ok("POST", EVENTS + "/reallocate", "{\"sourceFundId\":" + o.car() + ",\"destinationFundId\":"
                + o.vacation() + ",\"amount\":200}");
        assertThat(fundBalance(o.vacation())).isEqualTo("5100.00");
        assertThat(fundBalance(o.car())).isEqualTo("14800.00");
        ok("POST", "/api/savings/funds/" + o.car() + "/close", "{}");
        assertThat(fundBalance(o.car())).isEqualTo("0.00");
    }

    // ---- External deposit plus fund deposit ----

    private record Pair(long ira, long plain, long fund) {
    }

    /** Plenty of room in the pool; "IRA" is External, "Checking" is not; "Vacation" holds 1,000. */
    private Pair pair() throws Exception {
        long plain = account("Checking", "10000.00");
        long ira = account("IRA", "2000.00");
        external(ira, true);
        long fund = fund("Vacation");
        deposit(fund, "1000.00");
        return new Pair(ira, plain, fund);
    }

    private void assertNothingLinkedToAccount(long accountId, long eventsBefore, String balanceBefore)
            throws Exception {
        assertThat(accountEvents.count()).isEqualTo(eventsBefore);
        assertThat(accountBalance(accountId)).isEqualTo(balanceBefore);
    }

    @Test
    void ac13_externalDepositOnAFundDepositIsRefused() throws Exception {
        Pair p = pair();
        long tx = transaction("500.00");
        assertThat(linkFund(p.fund(), tx, "DEPOSIT_ALLOCATED").status()).isEqualTo(200);
        long events = accountEvents.count();

        Reply reply = linkAccount(p.ira(), tx, "DEPOSIT");

        assertThat(reply.status()).isEqualTo(400);
        assertThat(reply.message()).isEqualTo(
                "Already a deposit to fund \"Vacation\". It can't also be a deposit to an External account.");
        assertNothingLinkedToAccount(p.ira(), events, "2000.00");
        assertThat(fundBalance(p.fund())).isEqualTo("1500.00");
    }

    @Test
    void ac14_fundDepositOnAnExternalDepositIsRefusedEvenWithRoom() throws Exception {
        Pair p = pair();
        long tx = transaction("500.00");
        assertThat(linkAccount(p.ira(), tx, "DEPOSIT").status()).isEqualTo(200);
        long events = fundEvents.count();

        Reply reply = linkFund(p.fund(), tx, "DEPOSIT_ALLOCATED");

        assertThat(reply.status()).isEqualTo(400);
        assertThat(reply.message()).isEqualTo(
                "Already a deposit to External account \"IRA\". It can't also be a fund deposit.");
        assertThat(fundEvents.count()).isEqualTo(events);
        assertThat(fundBalance(p.fund())).isEqualTo("1000.00");
    }

    @ParameterizedTest
    @CsvSource({"bulk-link-transactions,1", "bulk-link-budget-item,1",
            "bulk-link-transactions,2", "bulk-link-budget-item,2"})
    void ac15_bulkExternalDepositRefusesTheWholeBatch(String endpoint, int fundLinked) throws Exception {
        Pair p = pair();
        Batch batch = batch(3, "100.00");
        for (int i = 0; i < fundLinked; i++) {
            assertThat(linkFund(p.fund(), batch.id(i + 1), "DEPOSIT_ALLOCATED").status()).isEqualTo(200);
        }
        long events = accountEvents.count();

        Reply reply = bulkAccount(endpoint, p.ira(), batch, "DEPOSIT");

        assertThat(reply.status()).as(reply.body()).isEqualTo(400);
        assertThat(reply.message()).isEqualTo("Nothing linked: " + fundLinked
                + " transaction(s) already a fund deposit. They can't also be deposits to an External account.");
        assertNothingLinkedToAccount(p.ira(), events, "2000.00");
    }

    @ParameterizedTest
    @CsvSource({"bulk-link-transactions,1", "bulk-link-budget-item,1",
            "bulk-link-transactions,2", "bulk-link-budget-item,2"})
    void ac16_bulkFundDepositRefusesTheWholeBatch(String endpoint, int externallyLinked) throws Exception {
        Pair p = pair();
        Batch batch = batch(3, "100.00");
        for (int i = 0; i < externallyLinked; i++) {
            assertThat(linkAccount(p.ira(), batch.id(i + 1), "DEPOSIT").status()).isEqualTo(200);
        }
        long events = fundEvents.count();

        Reply reply = bulkFund(endpoint, p.fund(), batch, "DEPOSIT_ALLOCATED");

        assertThat(reply.status()).as(reply.body()).isEqualTo(400);
        assertThat(reply.message()).isEqualTo("Nothing linked: " + externallyLinked
                + " transaction(s) already a deposit to an External account. They can't also be fund deposits.");
        assertThat(fundEvents.count()).isEqualTo(events);
        assertThat(fundBalance(p.fund())).isEqualTo("1000.00");
    }

    /** Links one transaction of the batch to both sides while IRA is not yet External. */
    private void doubleLink(Pair p, long tx) throws Exception {
        external(p.ira(), false);
        assertThat(linkFund(p.fund(), tx, "DEPOSIT_ALLOCATED").status()).isEqualTo(200);
        assertThat(linkAccount(p.ira(), tx, "DEPOSIT").status()).isEqualTo(200);
        external(p.ira(), true);
    }

    @ParameterizedTest
    @ValueSource(strings = {"bulk-link-transactions", "bulk-link-budget-item"})
    void ac17_doubleLinkedTransactionIsSkippedOnTheAccountSide(String endpoint) throws Exception {
        Pair p = pair();
        Batch batch = batch(3, "100.00");
        doubleLink(p, batch.id(0));

        Reply reply = bulkAccount(endpoint, p.ira(), batch, "DEPOSIT");

        assertThat(reply.status()).as(reply.body()).isEqualTo(200);
        assertThat(reply.json().get("linked").asInt()).isEqualTo(2);
        assertThat(reply.json().get("skipped").asInt()).isEqualTo(1);
        assertThat(accountBalance(p.ira())).isEqualTo("2300.00");
    }

    @ParameterizedTest
    @ValueSource(strings = {"bulk-link-transactions", "bulk-link-budget-item"})
    void ac17_doubleLinkedTransactionIsSkippedOnTheFundSide(String endpoint) throws Exception {
        Pair p = pair();
        Batch batch = batch(3, "100.00");
        doubleLink(p, batch.id(0));

        Reply reply = bulkFund(endpoint, p.fund(), batch, "DEPOSIT_ALLOCATED");

        assertThat(reply.status()).as(reply.body()).isEqualTo(200);
        assertThat(reply.json().get("linked").asInt()).isEqualTo(2);
        assertThat(reply.json().get("skipped").asInt()).isEqualTo(1);
        assertThat(fundBalance(p.fund())).isEqualTo("1300.00");
    }

    @ParameterizedTest
    @CsvSource({
            // fund type, account type, external account, fund linked first
            "WITHDRAWAL,DEPOSIT,true,true",
            "WITHDRAWAL,DEPOSIT,true,false",
            "DEPOSIT_ALLOCATED,WITHDRAWAL,true,true",
            "DEPOSIT_ALLOCATED,WITHDRAWAL,true,false",
            "WITHDRAWAL,WITHDRAWAL,true,true",
            "WITHDRAWAL,WITHDRAWAL,true,false",
            "DEPOSIT_ALLOCATED,DEPOSIT,false,true",
            "DEPOSIT_ALLOCATED,DEPOSIT,false,false",
            "DEPOSIT_ALLOCATED,WITHDRAWAL,false,true",
            "DEPOSIT_ALLOCATED,WITHDRAWAL,false,false",
            "WITHDRAWAL,DEPOSIT,false,true",
            "WITHDRAWAL,DEPOSIT,false,false",
            "WITHDRAWAL,WITHDRAWAL,false,true",
            "WITHDRAWAL,WITHDRAWAL,false,false"
    })
    void ac18_otherPairsAreAccepted(String fundType, String accountType, boolean useExternal, boolean fundFirst)
            throws Exception {
        Pair p = pair();
        long accountId = useExternal ? p.ira() : p.plain();
        long tx = transaction("100.00");

        Reply first = fundFirst ? linkFund(p.fund(), tx, fundType) : linkAccount(accountId, tx, accountType);
        Reply second = fundFirst ? linkAccount(accountId, tx, accountType) : linkFund(p.fund(), tx, fundType);

        assertThat(first.status()).as(first.body()).isEqualTo(200);
        assertThat(second.status()).as(second.body()).isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(strings = {"bulk-link-transactions", "bulk-link-budget-item"})
    void ac18_allowedPairsAreAcceptedInBulk(String endpoint) throws Exception {
        Pair p = pair();
        Batch batch = batch(3, "100.00");
        // fund withdrawals first, then External deposits
        assertThat(bulkFund(endpoint, p.fund(), batch, "WITHDRAWAL").status()).isEqualTo(200);
        Reply deposits = bulkAccount(endpoint, p.ira(), batch, "DEPOSIT");
        assertThat(deposits.status()).as(deposits.body()).isEqualTo(200);
        assertThat(deposits.json().get("linked").asInt()).isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(strings = {"bulk-link-transactions", "bulk-link-budget-item"})
    void ac18_externalWithdrawalsThenFundDepositsAreAcceptedInBulk(String endpoint) throws Exception {
        Pair p = pair();
        Batch batch = batch(3, "100.00");
        assertThat(bulkAccount(endpoint, p.ira(), batch, "WITHDRAWAL").status()).isEqualTo(200);
        Reply deposits = bulkFund(endpoint, p.fund(), batch, "DEPOSIT_ALLOCATED");
        assertThat(deposits.status()).as(deposits.body()).isEqualTo(200);
        assertThat(deposits.json().get("linked").asInt()).isEqualTo(3);
    }

    @Test
    void ac18_existingBalanceAndPoolChecksStillApply() throws Exception {
        Pair p = pair();
        // External withdrawal larger than the account
        assertThat(linkAccount(p.ira(), transaction("2000.01"), "WITHDRAWAL").status()).isEqualTo(400);
        // fund deposit larger than the room left in the pool (External balance not counted)
        long tx = transaction("9000.01");
        assertThat(linkAccount(p.ira(), tx, "WITHDRAWAL").status()).isEqualTo(400);
        Reply reply = linkFund(p.fund(), tx, "DEPOSIT_ALLOCATED");
        assertThat(reply.status()).isEqualTo(400);
        assertThat(reply.message()).contains("exceed savings pool");
    }

    // ---- existing double links ----

    private record Double500(long ira, long fund, long tx, long accountEvent, long fundEvent) {
    }

    /** 500 linked as a deposit to IRA (then 1,000 + 500) and to fund Retirement; IRA then External. */
    private Double500 doubleLinked500() throws Exception {
        account("Checking", "10000.00");
        long ira = account("IRA", "1000.00");
        long fund = fund("Retirement");
        long tx = transaction("500.00");
        Reply fundLink = linkFund(fund, tx, "DEPOSIT_ALLOCATED");
        Reply accountLink = linkAccount(ira, tx, "DEPOSIT");
        assertThat(fundLink.status()).isEqualTo(200);
        assertThat(accountLink.status()).isEqualTo(200);
        assertThat(pool()).isEqualTo("11500.00");
        external(ira, true);
        return new Double500(ira, fund, tx, accountLink.json().get("id").asLong(),
                fundLink.json().get("id").asLong());
    }

    @Test
    void ac20_switchingKeepsBothLinksAndBalances() throws Exception {
        Double500 d = doubleLinked500();

        assertThat(pool()).isEqualTo("10000.00");
        assertThat(accountBalance(d.ira())).isEqualTo("1500.00");
        assertThat(fundBalance(d.fund())).isEqualTo("500.00");
        JsonNode tx = ok("GET", "/api/transactions/" + d.tx(), null);
        assertThat(tx.get("linkedSavingsAccountId").asLong()).isEqualTo(d.ira());
        assertThat(tx.get("linkedSavingsFundId").asLong()).isEqualTo(d.fund());
    }

    @Test
    void ac21_transactionCanBeDeleted() throws Exception {
        Double500 d = doubleLinked500();
        ok("DELETE", "/api/transactions/" + d.tx(), null);
        assertThat(accountBalance(d.ira())).isEqualTo("1000.00");
        assertThat(fundBalance(d.fund())).isEqualTo("0.00");
    }

    @Test
    void ac21_dateCanChangeAndAmountCanBeLoweredEvenWhenFundsExceedThePool() throws Exception {
        Double500 d = doubleLinked500();
        // Make funds exceed the pool: 10,000 in Checking, then withdraw all but 100 of it.
        long filler = fund("Filler");
        deposit(filler, "9000.00");
        long checking = -1;
        for (JsonNode a : ok("GET", ACCOUNTS, null)) {
            if (a.get("name").asString().equals("Checking")) {
                checking = a.get("id").asLong();
            }
        }
        ok("POST", ACCOUNTS + "/" + checking + "/withdrawal", "{\"amount\":9900,\"eventDate\":\"2021-04-01\"}");

        ok("PUT", "/api/transactions/" + d.tx(), "{\"transactionDate\":\"2021-03-20\"}");
        ok("PUT", "/api/transactions/" + d.tx(), "{\"amount\":400}");

        assertThat(accountBalance(d.ira())).isEqualTo("1400.00");
        assertThat(fundBalance(d.fund())).isEqualTo("400.00");
        Reply raise = send("PUT", "/api/transactions/" + d.tx(), "{\"amount\":401}");
        assertThat(raise.status()).as(raise.body()).isEqualTo(400);
        assertThat(accountBalance(d.ira())).isEqualTo("1400.00");
        assertThat(fundBalance(d.fund())).isEqualTo("400.00");
    }

    @Test
    void ac21_amountCanBeRaisedWhenThePoolHasRoom() throws Exception {
        Double500 d = doubleLinked500();
        ok("PUT", "/api/transactions/" + d.tx(), "{\"amount\":600}");
        assertThat(accountBalance(d.ira())).isEqualTo("1600.00");
        assertThat(fundBalance(d.fund())).isEqualTo("600.00");
    }

    @Test
    void ac21_accountLinkCanBeRemoved() throws Exception {
        Double500 d = doubleLinked500();
        ok("DELETE", ACCOUNTS + "/events/" + d.accountEvent(), null);
        assertThat(accountBalance(d.ira())).isEqualTo("1000.00");
        assertThat(fundBalance(d.fund())).isEqualTo("500.00");
    }

    @Test
    void ac22_removedFundLinkCannotBeRestoredUntilSwitchedBack() throws Exception {
        Double500 d = doubleLinked500();
        ok("DELETE", EVENTS + "/" + d.fundEvent(), null);
        assertThat(fundBalance(d.fund())).isEqualTo("0.00");

        Reply again = linkFund(d.fund(), d.tx(), "DEPOSIT_ALLOCATED");
        assertThat(again.status()).isEqualTo(400);
        assertThat(again.message()).isEqualTo(
                "Already a deposit to External account \"IRA\". It can't also be a fund deposit.");

        external(d.ira(), false);
        assertThat(linkFund(d.fund(), d.tx(), "DEPOSIT_ALLOCATED").status()).isEqualTo(200);
        assertThat(fundBalance(d.fund())).isEqualTo("500.00");
    }

    // ---- unchanged behaviour ----

    /**
     * Was "the report returns the same response". Spec 2026-12-31-net-worth-and-savings-by-goal replaces that with
     * AC-9 and AC-10: the savings balance leaves External accounts out, everything else stays.
     */
    @Test
    void ac23_yearReportChangesOnlyInNetWorth() throws Exception {
        account("Checking", "10000.00");
        long ira = account("IRA", "1000.00");
        Batch batch = batch(3, "500.00");
        assertThat(bulkAccount("bulk-link-transactions", ira, batch, "DEPOSIT").status()).isEqualTo(200);
        JsonNode before = ok("GET", "/api/budgets/2021/report", null);
        assertThat(before.toString()).contains("1500");

        external(ira, true);
        JsonNode after = ok("GET", "/api/budgets/2021/report", null);

        assertSavings(before, "11000", "12500", "1500");
        assertSavings(after, "10000", "10000", "0");
        var restBefore = (tools.jackson.databind.node.ObjectNode) before.deepCopy();
        var restAfter = (tools.jackson.databind.node.ObjectNode) after.deepCopy();
        restBefore.remove("netWorth");
        restAfter.remove("netWorth");
        assertThat(restAfter).isEqualTo(restBefore);
        assertThat(restAfter.toString()).contains("1500");

        external(ira, false);
        assertThat(ok("GET", "/api/budgets/2021/report", null)).isEqualTo(before);
    }

    private static void assertSavings(JsonNode report, String start, String end, String change) {
        JsonNode savings = report.get("netWorth").get("savings");
        assertThat(savings.get("start").decimalValue()).isEqualByComparingTo(start);
        assertThat(savings.get("end").decimalValue()).isEqualByComparingTo(end);
        assertThat(savings.get("change").decimalValue()).isEqualByComparingTo(change);
    }

    @Test
    void ac24_depositsWithdrawalsEditsAndHistoryWorkOnAnExternalAccount() throws Exception {
        account("Checking", "100.00");
        long ira = account("IRA", "1000.00");
        external(ira, true);
        String base = ACCOUNTS + "/" + ira;

        long depositId = ok("POST", base + "/deposit", "{\"amount\":50,\"eventDate\":\"2021-02-01\"}")
                .get("id").asLong();
        ok("POST", base + "/withdrawal", "{\"amount\":20,\"eventDate\":\"2021-02-02\"}");
        ok("PUT", ACCOUNTS + "/events/" + depositId, "{\"amount\":70,\"eventDate\":\"2021-02-01\",\"note\":\"edited\"}");
        assertThat(accountBalance(ira)).isEqualTo("1050.00");
        assertThat(ok("GET", base + "/events", null).size()).isEqualTo(3);
        assertThat(ok("GET", base + "/event-months", null).get("months").size()).isEqualTo(2);
        ok("DELETE", ACCOUNTS + "/events/" + depositId, null);
        assertThat(accountBalance(ira)).isEqualTo("980.00");
        assertThat(linkAccount(ira, transaction("10.00"), "DEPOSIT").status()).isEqualTo(200);
        assertThat(accountBalance(ira)).isEqualTo("990.00");
        assertThat(pool()).isEqualTo("100.00");
    }

    // ---- usage lines ----

    private List<String> usageFor(long accountId, String body) throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(UsageRecorder.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            ok("PUT", ACCOUNTS + "/" + accountId, body);
        } finally {
            logger.detachAppender(appender);
        }
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage)
                .map(l -> l.substring(l.indexOf("action=") + 7)).toList();
    }

    @Test
    void ac25_usageLines() throws Exception {
        long id = account("IRA", "1000.00");

        assertThat(usageFor(id, "{\"isExternal\":true}"))
                .containsExactly("SAVINGS_ACCOUNT_DETAILS_CHANGED");
        assertThat(usageFor(id, "{\"isExternal\":true}")).isEmpty();
        assertThat(usageFor(id, "{\"isExternal\":false,\"balance\":1200}"))
                .containsExactlyInAnyOrder("SAVINGS_ACCOUNT_DETAILS_CHANGED", "SAVINGS_ACCOUNT_BALANCE_CHANGED");
        assertThat(usageFor(id, "{\"isExternal\":false}")).isEmpty();
        // the whole form, as the dialog sends it, with only the switch changed
        assertThat(usageFor(id, "{\"name\":\"IRA\",\"balance\":1200,\"isExternal\":true}"))
                .containsExactly("SAVINGS_ACCOUNT_DETAILS_CHANGED");
    }
}
