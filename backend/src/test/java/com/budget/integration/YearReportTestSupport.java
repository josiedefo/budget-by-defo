package com.budget.integration;

import com.budget.repository.BudgetItemRepository;
import com.budget.repository.BudgetRepository;
import com.budget.repository.PlanRepository;
import com.budget.repository.SavingsAccountEventRepository;
import com.budget.repository.SavingsAccountRepository;
import com.budget.repository.SavingsEventRepository;
import com.budget.repository.SavingsFundRepository;
import com.budget.repository.TransactionRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Builds year report data through the app's own endpoints. Every report fetched through {@link #report}
 * is also checked for the spec's two ways of reaching total saved.
 */
abstract class YearReportTestSupport {

    @Autowired protected MockMvc mockMvc;
    @Autowired protected ObjectMapper objectMapper;
    @Autowired protected EntityManager entityManager;
    @Autowired private SavingsAccountEventRepository accountEventRepository;
    @Autowired private SavingsEventRepository fundEventRepository;
    @Autowired private SavingsAccountRepository accountRepository;
    @Autowired private SavingsFundRepository fundRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private PlanRepository planRepository;
    @Autowired private BudgetItemRepository budgetItemRepository;
    @Autowired private BudgetRepository budgetRepository;

    private final Map<String, Long> budgetIds = new HashMap<>();
    private final Map<String, Long> sectionIds = new HashMap<>();
    private final Map<String, Long> itemIds = new HashMap<>();

    /** "Use one fixture at a time, with no other savings accounts or funds." */
    @BeforeEach
    void startEmpty() {
        budgetIds.clear();
        sectionIds.clear();
        itemIds.clear();
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            return;
        }
        accountEventRepository.deleteAll();
        fundEventRepository.deleteAll();
        accountRepository.deleteAll();
        fundRepository.deleteAll();
        transactionRepository.deleteAll();
        planRepository.deleteAll();
        budgetItemRepository.deleteAll();
        budgetRepository.deleteAll();
        flush();
    }

    /** A request in production starts with an empty persistence context; do the same here. */
    protected void flush() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            entityManager.flush();
            entityManager.clear();
        }
    }

    protected JsonNode call(MockHttpServletRequestBuilder request, String json) throws Exception {
        flush();
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        var response = mockMvc.perform(request).andReturn().getResponse();
        assertThat(response.getStatus())
                .as("status of setup/request, body: %s", response.getContentAsString())
                .isBetween(200, 299);
        String body = response.getContentAsString();
        return body.isEmpty() ? null : objectMapper.readTree(body);
    }

    // ---- budgets and transactions ----

    protected long budget(int year, int month) throws Exception {
        String key = year + "-" + month;
        Long id = budgetIds.get(key);
        if (id != null) {
            return id;
        }
        JsonNode budget = call(get("/api/budgets/" + year + "/" + month), null);
        id = budget.get("id").asLong();
        budgetIds.put(key, id);
        for (JsonNode section : budget.get("sections")) {
            String sectionKey = key + "/" + section.get("name").asString();
            sectionIds.put(sectionKey, section.get("id").asLong());
            for (JsonNode item : section.get("items")) {
                itemIds.put(sectionKey + "/" + item.get("name").asString(), item.get("id").asLong());
            }
        }
        return id;
    }

    protected long section(int year, int month, String name, boolean income) throws Exception {
        long budgetId = budget(year, month);
        String key = year + "-" + month + "/" + name;
        Long id = sectionIds.get(key);
        if (id == null) {
            id = call(post("/api/sections"),
                    "{\"budgetId\":" + budgetId + ",\"name\":\"" + name + "\",\"isIncome\":" + income + "}")
                    .get("id").asLong();
            sectionIds.put(key, id);
        }
        return id;
    }

    /** "Section/Item"; the section "Income" is an income section, every other one is not. */
    protected long item(int year, int month, String path) throws Exception {
        String[] parts = path.split("/", 2);
        return item(year, month, parts[0], parts[1], parts[0].equals("Income"));
    }

    protected long item(int year, int month, String sectionName, String itemName, boolean income) throws Exception {
        long sectionId = section(year, month, sectionName, income);
        String key = year + "-" + month + "/" + sectionName + "/" + itemName;
        Long id = itemIds.get(key);
        if (id == null) {
            id = call(post("/api/items"), "{\"sectionId\":" + sectionId + ",\"name\":\"" + itemName + "\"}")
                    .get("id").asLong();
            itemIds.put(key, id);
        }
        return id;
    }

    protected void plan(int year, int month, String path, String amount) throws Exception {
        call(put("/api/items/" + item(year, month, path)), "{\"plannedAmount\":" + amount + "}");
    }

    protected void exclude(long itemId) throws Exception {
        call(put("/api/items/" + itemId), "{\"isExcludedFromBudget\":true}");
    }

    protected long transaction(String type, String date, String merchant, String amount,
                               Long sectionId, Long itemId) throws Exception {
        String json = "{\"type\":\"" + type + "\",\"transactionDate\":\"" + date + "\",\"merchant\":\"" + merchant
                + "\",\"amount\":" + amount
                + (sectionId == null ? "" : ",\"sectionId\":" + sectionId)
                + (itemId == null ? "" : ",\"budgetItemId\":" + itemId) + "}";
        return call(post("/api/transactions"), json).get("id").asLong();
    }

    /** A counted transaction: dated inside the month of its item. */
    protected long counted(String type, String date, String path, String amount) throws Exception {
        int year = Integer.parseInt(date.substring(0, 4));
        int month = Integer.parseInt(date.substring(5, 7));
        long itemId = item(year, month, path);
        String sectionName = path.split("/", 2)[0];
        long sectionId = sectionIds.get(year + "-" + month + "/" + sectionName);
        return transaction(type, date, path, amount, sectionId, itemId);
    }

    protected long expense(String date, String path, String amount) throws Exception {
        return counted("EXPENSE", date, path, amount);
    }

    protected long income(String date, String path, String amount) throws Exception {
        return counted("INCOME", date, path, amount);
    }

    // ---- savings ----

    protected long account(String name, String balance, String asOf) throws Exception {
        return call(post("/api/savings/accounts"),
                "{\"name\":\"" + name + "\",\"balance\":" + balance + ",\"asOfDate\":\"" + asOf + "\"}")
                .get("id").asLong();
    }

    protected long accountDeposit(long accountId, String amount, String date) throws Exception {
        return call(post("/api/savings/accounts/" + accountId + "/deposit"),
                "{\"amount\":" + amount + ",\"eventDate\":\"" + date + "\"}").get("id").asLong();
    }

    protected long accountWithdrawal(long accountId, String amount, String date) throws Exception {
        return call(post("/api/savings/accounts/" + accountId + "/withdrawal"),
                "{\"amount\":" + amount + ",\"eventDate\":\"" + date + "\"}").get("id").asLong();
    }

    protected void removeAccount(long accountId) throws Exception {
        call(delete("/api/savings/accounts/" + accountId), null);
    }

    protected void linkAccount(long transactionId, long accountId, String eventType) throws Exception {
        call(post("/api/savings/accounts/" + accountId + "/link-transaction"),
                "{\"transactionId\":" + transactionId + ",\"eventType\":\"" + eventType + "\"}");
    }

    protected long fund(String name, String target) throws Exception {
        String goal = target == null ? "\"NO_GOAL\"" : "\"TARGET\",\"targetAmount\":" + target;
        return call(post("/api/savings/funds"), "{\"name\":\"" + name + "\",\"goalType\":" + goal + "}")
                .get("id").asLong();
    }

    protected long fundDeposit(long fundId, String amount, String date) throws Exception {
        return call(post("/api/savings/events/deposit"),
                "{\"targetFundId\":" + fundId + ",\"amount\":" + amount + ",\"eventDate\":\"" + date + "\"}")
                .get("id").asLong();
    }

    protected void fundWithdrawal(long fundId, String amount, String date) throws Exception {
        call(post("/api/savings/events/withdrawal"),
                "{\"fundId\":" + fundId + ",\"amount\":" + amount + ",\"eventDate\":\"" + date + "\"}");
    }

    protected void reallocate(long from, long to, String amount) throws Exception {
        call(post("/api/savings/events/reallocate"),
                "{\"sourceFundId\":" + from + ",\"destinationFundId\":" + to + ",\"amount\":" + amount + "}");
    }

    protected void closeFund(long fundId, String date) throws Exception {
        call(post("/api/savings/funds/" + fundId + "/close"), "{\"closedDate\":\"" + date + "\"}");
    }

    protected void linkFund(long transactionId, long fundId, String eventType) throws Exception {
        call(post("/api/savings/events/link-transaction"),
                "{\"transactionId\":" + transactionId + ",\"fundId\":" + fundId
                        + ",\"eventType\":\"" + eventType + "\"}");
    }

    // ---- fixtures from the spec ----

    protected record FixtureE(long account, long fund, long transfer, long roth, long trip) {}

    protected FixtureE fixtureE() throws Exception {
        long account = account("Main savings", "40000.00", "2023-12-31");
        accountDeposit(account, "300.00", "2024-01-20");
        long fund = fund("Emergency fund", "30000");
        fundDeposit(fund, "22000.00", "2024-01-05");

        income("2024-01-02", "Income/Salary", "100000.00");
        expense("2024-01-03", "Food/Groceries", "86000.00");
        long transfer = expense("2024-01-04", "Savings/Emergency", "7000.00");
        long roth = expense("2024-01-05", "Savings/Roth IRA", "2000.00");
        long trip = expense("2024-01-06", "Vacation/Trip", "2000.00");
        linkAccount(transfer, account, "DEPOSIT");
        linkAccount(trip, account, "WITHDRAWAL");
        return new FixtureE(account, fund, transfer, roth, trip);
    }

    protected void fixtureV() throws Exception {
        long account = account("Main savings", "40000.00", "2022-12-31");
        long fund = fund("Vacation", null);
        fundDeposit(fund, "5000.00", "2022-12-31");

        income("2023-01-02", "Income/Salary", "100000.00");
        expense("2023-01-03", "Food/Groceries", "86000.00");
        long in = expense("2023-01-04", "Savings/Emergency", "9000.00");
        long back = income("2023-01-05", "Income/From savings", "2000.00");
        long flights = expense("2023-01-06", "Vacation/Flights", "1800.00");
        linkAccount(in, account, "DEPOSIT");
        linkAccount(back, account, "WITHDRAWAL");
        linkFund(flights, fund, "WITHDRAWAL");
    }

    // ---- reading the report ----

    protected JsonNode report(int year) throws Exception {
        flush();
        var response = mockMvc.perform(get("/api/budgets/" + year + "/report")).andReturn().getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        JsonNode report = objectMapper.readTree(response.getContentAsString());
        BigDecimal totalSaved = dec(report, "totalSaved");
        assertThat(dec(report, "leftOver").add(dec(report, "movedIn")).subtract(dec(report, "takenOut")))
                .as("totalSaved = leftOver + movedIn - takenOut").isEqualByComparingTo(totalSaved);
        assertThat(dec(report, "earnedIncome").subtract(dec(report, "livingCosts"))
                .subtract(dec(report, "needsLink.amount")))
                .as("totalSaved = earnedIncome - livingCosts - needsLink").isEqualByComparingTo(totalSaved);
        return report;
    }

    protected static JsonNode at(JsonNode node, String path) {
        JsonNode current = node;
        for (String part : path.split("\\.")) {
            current = part.matches("\\d+") ? current.get(Integer.parseInt(part)) : current.get(part);
            assertThat(current).as("field %s of %s", part, path).isNotNull();
        }
        return current;
    }

    protected static BigDecimal dec(JsonNode node, String path) {
        JsonNode value = at(node, path);
        assertThat(value.isNumber()).as("%s is a number, was %s", path, value).isTrue();
        return value.decimalValue();
    }

    protected static void money(JsonNode node, String path, String expected) {
        assertThat(dec(node, path)).as(path).isEqualByComparingTo(expected);
    }

    protected static void isNull(JsonNode node, String path) {
        assertThat(at(node, path).isNull()).as("%s is null, was %s", path, at(node, path)).isTrue();
    }

    /** The row of a list whose given field equals the value, or null. */
    protected static JsonNode row(JsonNode list, String field, String value) {
        for (JsonNode element : list) {
            if (value.equals(element.get(field).asString())) {
                return element;
            }
        }
        return null;
    }
}
