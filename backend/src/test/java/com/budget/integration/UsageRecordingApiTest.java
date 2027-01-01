package com.budget.integration;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.budget.usage.UsageInterceptor;
import com.budget.usage.UsageRecorder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** Repeated actions: what the server records, with sign-in required. */
@SpringBootTest(properties = {
        "budget.auth.local-mode=false",
        "BUDGET_AUTH_GOOGLE_CLIENT_ID=dummy-client-id",
        "BUDGET_AUTH_GOOGLE_CLIENT_SECRET=dummy-client-secret",
        "BUDGET_AUTH_ALLOWED_EMAILS=alex@example.com",
        "spring.datasource.url=jdbc:h2:mem:usage-recording;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DEFAULT_NULL_ORDERING=HIGH;NON_KEYWORDS=YEAR,MONTH,VALUE;"
                + "DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class UsageRecordingApiTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String EMAIL = "alex@example.com";
    private static final String LINE =
            "BUDGET_USAGE v1 at=\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z action=[A-Z_]+";
    /** Every test uses its own year so that data from one test cannot affect another. */
    private static int nextYear = 2040;

    @Autowired
    private MockMvc mvc;

    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger(UsageRecorder.class);

    private int year;
    private long budgetId;
    private long sectionId;
    private long otherSectionId;
    private long itemId;
    private long otherItemId;

    @BeforeEach
    void setUp() throws Exception {
        appender.start();
        logger.addAppender(appender);
        year = nextYear++;
        JsonNode budget = ok("POST", "/api/budgets?year=" + year + "&month=1", null);
        budgetId = budget.get("id").asLong();
        sectionId = ok("POST", "/api/sections", "{\"budgetId\":" + budgetId + ",\"name\":\"Pets\"}")
                .get("id").asLong();
        otherSectionId = ok("POST", "/api/sections", "{\"budgetId\":" + budgetId + ",\"name\":\"Hobbies\"}")
                .get("id").asLong();
        itemId = newItem("Food");
        otherItemId = newItem("Vet");
        clear();
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(appender);
    }

    // ---- helpers ----

    private MockHttpServletRequestBuilder signedIn(String method, String path, String body) {
        MockHttpServletRequestBuilder builder = request(HttpMethod.valueOf(method), path)
                .with(oidcLogin().idToken(t -> t.claim("email", EMAIL).claim("email_verified", true)))
                .with(csrf());
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return builder;
    }

    private MvcResult send(String method, String path, String body) throws Exception {
        return mvc.perform(signedIn(method, path, body)).andReturn();
    }

    private JsonNode ok(String method, String path, String body) throws Exception {
        MvcResult result = send(method, path, body);
        String content = result.getResponse().getContentAsString();
        assertThat(result.getResponse().getStatus()).as("%s %s -> %s", method, path, content).isBetween(200, 299);
        return content.isBlank() ? null : JSON.readTree(content);
    }

    private void clear() {
        appender.list.clear();
    }

    private List<String> lines() {
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    private List<String> codes() {
        return lines().stream().map(l -> l.substring(l.indexOf("action=") + 7)).toList();
    }

    /** Performs one successful request and returns the codes recorded for it alone. */
    private List<String> recorded(String method, String path, String body) throws Exception {
        clear();
        ok(method, path, body);
        return codes();
    }

    private long newItem(String name) throws Exception {
        return ok("POST", "/api/items", "{\"sectionId\":" + sectionId + ",\"name\":\"" + name
                + "\",\"plannedAmount\":100.00}").get("id").asLong();
    }

    private String transactionBody(String extra) {
        return "{\"type\":\"EXPENSE\",\"transactionDate\":\"" + year + "-01-05\",\"merchant\":\"Shop\","
                + "\"amount\":10.00" + extra + "}";
    }

    private long newTransaction(String extra) throws Exception {
        return ok("POST", "/api/transactions", transactionBody(extra)).get("id").asLong();
    }

    private String categorized() {
        return ",\"sectionId\":" + sectionId + ",\"budgetItemId\":" + itemId;
    }

    private long newAccount() throws Exception {
        return ok("POST", "/api/savings/accounts", "{\"name\":\"Bank " + year
                + "\",\"balance\":10000.00,\"asOfDate\":\"2020-01-01\"}").get("id").asLong();
    }

    private long newFund(String goal) throws Exception {
        return ok("POST", "/api/savings/funds", "{\"name\":\"Fund " + year + " " + System.nanoTime()
                + "\",\"goalType\":\"" + goal + "\"}").get("id").asLong();
    }

    private String money(String extra) {
        return "{\"amount\":5.00,\"eventDate\":\"2020-02-01\"" + extra + "}";
    }

    // ---- AC-1 ----

    @Test
    void ac1_everyFixedKindEndpointRecordsExactlyOneLine() throws Exception {
        Set<String> exercised = new HashSet<>();
        List<String> wrong = new ArrayList<>();

        class Check {
            JsonNode run(String key, String path, String body) throws Exception {
                clear();
                JsonNode reply = ok(key.split(" ")[0], path, body);
                String expected = UsageInterceptor.ACTIONS.get(key).orElseThrow().name();
                if (!codes().equals(List.of(expected))) {
                    wrong.add(key + " recorded " + codes() + ", expected " + expected);
                }
                exercised.add(key);
                return reply;
            }
        }
        Check check = new Check();

        long t1 = check.run("POST /api/transactions", "/api/transactions", transactionBody(categorized()))
                .get("id").asLong();
        check.run("DELETE /api/transactions/{id}", "/api/transactions/" + t1, null);
        long t2 = newTransaction("");
        check.run("DELETE /api/transactions/bulk", "/api/transactions/bulk", "{\"ids\":[" + t2 + "]}");
        check.run("POST /api/transactions/import", "/api/transactions/import",
                "{\"columnMapping\":{\"date\":0,\"merchant\":1,\"amount\":2},\"rows\":[[\"" + year
                        + "-01-09\",\"Imp\",\"-3.00\"]]}");

        long item = check.run("POST /api/items", "/api/items",
                "{\"sectionId\":" + sectionId + ",\"name\":\"Toys\"}").get("id").asLong();
        check.run("DELETE /api/items/{id}", "/api/items/" + item, null);

        long section = check.run("POST /api/sections", "/api/sections",
                "{\"budgetId\":" + budgetId + ",\"name\":\"Extra\"}").get("id").asLong();
        check.run("PUT /api/sections/{id}", "/api/sections/" + section, "{\"name\":\"Extra 2\"}");
        check.run("DELETE /api/sections/{id}", "/api/sections/" + section, null);

        check.run("POST /api/budgets", "/api/budgets?year=" + year + "&month=2", null);
        check.run("POST /api/budgets/{year}/{month}/copy", "/api/budgets/" + year + "/3/copy",
                "{\"sourceYear\":" + year + ",\"sourceMonth\":1}");

        long plan = check.run("POST /api/plans", "/api/plans",
                "{\"budgetItemId\":" + itemId + ",\"year\":" + year + ",\"month\":1}").get("id").asLong();
        check.run("PUT /api/plans/{id}", "/api/plans/" + plan, "{\"items\":[{\"name\":\"a\",\"amount\":1}]}");
        check.run("DELETE /api/plans/{id}", "/api/plans/" + plan, null);

        long salary = check.run("POST /api/salaries", "/api/salaries",
                "{\"name\":\"Job\",\"regularAmount\":100,\"federalTax\":1,\"medicare\":1,\"socialSecurity\":1}")
                .get("id").asLong();
        check.run("PUT /api/salaries/{id}", "/api/salaries/" + salary, "{\"name\":\"Job 2\"}");
        check.run("DELETE /api/salaries/{id}", "/api/salaries/" + salary, null);

        long sub = check.run("POST /api/subscriptions", "/api/subscriptions",
                "{\"name\":\"Music\",\"amount\":9.99}").get("id").asLong();
        check.run("PUT /api/subscriptions/{id}", "/api/subscriptions/" + sub,
                "{\"name\":\"Music 2\",\"amount\":9.99}");
        check.run("DELETE /api/subscriptions/{id}", "/api/subscriptions/" + sub, null);

        long account = check.run("POST /api/savings/accounts", "/api/savings/accounts",
                "{\"name\":\"Acc " + year + "\",\"balance\":10000.00}").get("id").asLong();
        String accounts = "/api/savings/accounts/" + account;
        long entry = check.run("POST /api/savings/accounts/{id}/deposit", accounts + "/deposit", money(""))
                .get("id").asLong();
        check.run("POST /api/savings/accounts/{id}/withdrawal", accounts + "/withdrawal", money(""));
        check.run("PUT /api/savings/accounts/events/{eventId}", "/api/savings/accounts/events/" + entry,
                money(""));
        long t3 = newTransaction(categorized());
        check.run("POST /api/savings/accounts/{id}/link-transaction", accounts + "/link-transaction",
                "{\"transactionId\":" + t3 + ",\"eventType\":\"DEPOSIT\"}");
        check.run("POST /api/savings/accounts/{id}/bulk-link-budget-item", accounts + "/bulk-link-budget-item",
                "{\"budgetItemId\":" + itemId + ",\"eventType\":\"DEPOSIT\"}");
        check.run("POST /api/savings/accounts/{id}/bulk-link-transactions", accounts + "/bulk-link-transactions",
                "{\"transactionIds\":[" + t3 + "],\"eventType\":\"DEPOSIT\"}");

        long fund = check.run("POST /api/savings/funds", "/api/savings/funds",
                "{\"name\":\"F " + year + "\",\"goalType\":\"NO_GOAL\"}").get("id").asLong();
        check.run("PUT /api/savings/funds/{id}", "/api/savings/funds/" + fund,
                "{\"name\":\"F2 " + year + "\",\"goalType\":\"NO_GOAL\"}");
        long fundEntry = check.run("POST /api/savings/events/deposit", "/api/savings/events/deposit",
                money(",\"targetFundId\":" + fund)).get("id").asLong();
        check.run("POST /api/savings/events/withdrawal", "/api/savings/events/withdrawal",
                "{\"amount\":1.00,\"eventDate\":\"2020-02-01\",\"fundId\":" + fund + "}");
        long fund2 = newFund("NO_GOAL");
        check.run("POST /api/savings/events/reallocate", "/api/savings/events/reallocate",
                "{\"sourceFundId\":" + fund + ",\"destinationFundId\":" + fund2 + ",\"amount\":1.00}");
        check.run("PUT /api/savings/events/{id}", "/api/savings/events/" + fundEntry, money(""));
        check.run("POST /api/savings/events/link-transaction", "/api/savings/events/link-transaction",
                "{\"transactionId\":" + t3 + ",\"fundId\":" + fund + ",\"eventType\":\"DEPOSIT_ALLOCATED\"}");
        check.run("POST /api/savings/events/bulk-link-budget-item", "/api/savings/events/bulk-link-budget-item",
                "{\"budgetItemId\":" + itemId + ",\"fundId\":" + fund + ",\"eventType\":\"DEPOSIT_ALLOCATED\"}");
        check.run("POST /api/savings/events/bulk-link-transactions",
                "/api/savings/events/bulk-link-transactions",
                "{\"transactionIds\":[" + t3 + "],\"fundId\":" + fund + ",\"eventType\":\"DEPOSIT_ALLOCATED\"}");

        long payoutFund = ok("POST", "/api/savings/funds", "{\"name\":\"Payout " + year
                + "\",\"goalType\":\"SPEND_DOWN\",\"targetAmount\":100,\"payoutAmount\":5,\"payoutDate\":\"2020-01-01\"}").get("id").asLong();
        ok("POST", "/api/savings/events/deposit", money(",\"targetFundId\":" + payoutFund));
        check.run("POST /api/savings/events/payout/{fundId}", "/api/savings/events/payout/" + payoutFund, null);
        check.run("POST /api/savings/funds/{id}/close", "/api/savings/funds/" + fund2 + "/close", "{}");
        check.run("DELETE /api/savings/funds/{id}", "/api/savings/funds/" + fund2, null);
        check.run("DELETE /api/savings/accounts/{id}", accounts, null);

        long netWorthItem = check.run("POST /api/net-worth/items", "/api/net-worth/items",
                "{\"name\":\"Item " + year + "\",\"owed\":false}").get("id").asLong();
        check.run("PUT /api/net-worth/items/{id}", "/api/net-worth/items/" + netWorthItem,
                "{\"name\":\"Item2 " + year + "\",\"owed\":true}");
        check.run("PUT /api/net-worth/values", "/api/net-worth/values", "{\"values\":[{\"itemId\":" + netWorthItem
                + ",\"date\":\"2020-02-01\",\"amount\":5.00}]}");
        check.run("DELETE /api/net-worth/items/{id}", "/api/net-worth/items/" + netWorthItem, null);

        assertThat(wrong).isEmpty();
        assertThat(exercised).isEqualTo(UsageInterceptor.ACTIONS.entrySet().stream()
                .filter(e -> e.getValue().isPresent()).map(java.util.Map.Entry::getKey)
                .collect(Collectors.toSet()));
    }

    // ---- AC-2, AC-3 ----

    @Test
    void ac2_ac3_linesInTheRealLogHoldOnlyTimeAndKind(CapturedOutput output) throws Exception {
        clear();
        int from = output.getOut().length();
        long id = ok("POST", "/api/transactions", "{\"type\":\"EXPENSE\",\"transactionDate\":\"" + year
                + "-01-05\",\"merchant\":\"Zebra Shop\",\"amount\":47.31,\"note\":\"secret note\"}")
                .get("id").asLong();
        ok("PUT", "/api/transactions/" + id, "{\"merchant\":\"Zebra Shop 2\",\"amount\":47.32,"
                + "\"note\":\"secret note 2\"" + categorized() + "}");

        assertThat(lines()).hasSize(5).allMatch(l -> l.matches(LINE));
        List<String> printed = output.getOut().substring(from).lines()
                .filter(l -> l.contains("BUDGET_USAGE")).toList();
        assertThat(printed).hasSize(5).allSatisfy(l -> {
            assertThat(l.substring(l.indexOf("BUDGET_USAGE"))).matches(LINE);
            assertThat(l).doesNotContain("Zebra", "47.3", "secret note", EMAIL);
        });
    }

    // ---- AC-4 ----

    @Test
    void ac4_refusedRequestsRecordNothing() throws Exception {
        String body = transactionBody("");
        // 400 validation, 400 unreadable body, 400 business rule, 404
        assertThat(send("POST", "/api/transactions", "{}").getResponse().getStatus()).isEqualTo(400);
        assertThat(send("POST", "/api/transactions", "{nope").getResponse().getStatus()).isEqualTo(400);
        long account = newAccount();
        clear();
        assertThat(send("POST", "/api/savings/accounts/" + account + "/withdrawal",
                "{\"amount\":999999,\"eventDate\":\"2020-02-01\"}").getResponse().getStatus()).isEqualTo(400);
        assertThat(send("DELETE", "/api/transactions/999999", null).getResponse().getStatus()).isEqualTo(404);
        assertThat(send("PUT", "/api/items/999999", "{\"name\":\"x\"}").getResponse().getStatus()).isEqualTo(404);
        // 401 signed out
        assertThat(mvc.perform(request(HttpMethod.POST, "/api/transactions").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getStatus()).isEqualTo(401);
        // 403 no CSRF token
        assertThat(mvc.perform(request(HttpMethod.POST, "/api/transactions")
                        .with(oidcLogin().idToken(t -> t.claim("email", EMAIL)))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
        // an email that is not on the list
        assertThat(mvc.perform(request(HttpMethod.POST, "/api/transactions").with(csrf())
                        .with(oidcLogin().idToken(t -> t.claim("email", "eve@example.com")))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getStatus()).isEqualTo(401);

        assertThat(lines()).isEmpty();
    }

    @Test
    void ac4_unhandledExceptionRecordsNothing() throws Exception {
        String tooLong = "x".repeat(2000);

        assertThatThrownBy(() -> send("POST", "/api/transactions", "{\"type\":\"EXPENSE\",\"transactionDate\":\""
                + year + "-01-05\",\"merchant\":\"" + tooLong + "\",\"amount\":1}"))
                .isInstanceOf(Exception.class);

        assertThat(lines()).isEmpty();
    }

    @Test
    void ac4_editThatFailsAfterChangesWereNotedRecordsNothing() throws Exception {
        long account = newAccount();
        long id = newTransaction("");
        ok("POST", "/api/savings/accounts/" + account + "/link-transaction",
                "{\"transactionId\":" + id + ",\"eventType\":\"WITHDRAWAL\"}");
        clear();

        // Raising the amount would take the linked account below zero
        assertThat(send("PUT", "/api/transactions/" + id, "{\"amount\":999999}").getResponse().getStatus())
                .isEqualTo(400);
        // A database failure when the edit is saved
        assertThatThrownBy(() -> send("PUT", "/api/transactions/" + id,
                "{\"merchant\":\"" + "x".repeat(2000) + "\"}")).isInstanceOf(Exception.class);

        assertThat(lines()).isEmpty();
    }

    // ---- AC-5 ----

    @Test
    void ac5_getRequestsRecordNothing() throws Exception {
        long id = newTransaction("");
        clear();
        for (String path : List.of("/api/transactions", "/api/transactions/" + id,
                "/api/budgets/" + year + "/7", "/api/budgets/" + year, "/api/plans?year=" + year + "&month=1","/api/salaries",
                "/api/subscriptions", "/api/savings/accounts", "/api/savings/funds",
                "/api/savings/funds/summary")) {
            ok("GET", path, null);
        }

        assertThat(lines()).isEmpty();
    }

    // ---- AC-9, AC-10 ----

    @Test
    void ac9_importingEightyTransactionsRecordsOneLine() throws Exception {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 80; i++) {
            rows.append(i == 0 ? "" : ",").append("[\"").append(year).append("-01-10\",\"M").append(i)
                    .append("\",\"-1.00\"]");
        }
        clear();
        JsonNode imported = ok("POST", "/api/transactions/import",
                "{\"columnMapping\":{\"date\":0,\"merchant\":1,\"amount\":2},\"rows\":[" + rows + "]}");

        assertThat(imported.size()).isEqualTo(80);
        assertThat(codes()).containsExactly("TRANSACTIONS_IMPORTED");
    }

    @Test
    void ac10_bulkActionsOnFiveTransactionsRecordOneLineEach() throws Exception {
        long account = newAccount();
        long fund = newFund("NO_GOAL");
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ids.add(newTransaction(""));
        }
        String list = ids.stream().map(String::valueOf).collect(Collectors.joining(","));

        assertThat(recorded("POST", "/api/savings/accounts/" + account + "/bulk-link-transactions",
                "{\"transactionIds\":[" + list + "],\"eventType\":\"DEPOSIT\"}"))
                .containsExactly("ACCOUNT_SELECTION_BULK_LINKED");
        assertThat(recorded("POST", "/api/savings/events/bulk-link-transactions",
                "{\"transactionIds\":[" + list + "],\"fundId\":" + fund + ",\"eventType\":\"DEPOSIT_ALLOCATED\"}"))
                .containsExactly("FUND_SELECTION_BULK_LINKED");
        assertThat(recorded("DELETE", "/api/transactions/bulk", "{\"ids\":[" + list + "]}"))
                .containsExactly("TRANSACTIONS_BULK_DELETED");
    }

    // ---- AC-11 to AC-16 ----

    @Test
    void ac11_categorizingWithAllOtherFieldsUnchangedRecordsOnlyCategorized() throws Exception {
        long id = newTransaction(",\"note\":\"n\"");

        assertThat(recorded("PUT", "/api/transactions/" + id,
                transactionBody(",\"note\":\"n\"" + categorized())))
                .containsExactly("TRANSACTION_CATEGORIZED");
    }

    @Test
    void ac11_settingOnlyASectionOnAnUncategorizedTransactionIsCategorized() throws Exception {
        long id = newTransaction("");

        assertThat(recorded("PUT", "/api/transactions/" + id, "{\"sectionId\":" + sectionId + "}"))
                .containsExactly("TRANSACTION_CATEGORIZED");
    }

    @Test
    void ac12_changingSectionOrItemOfACategorizedTransactionIsRecategorized() throws Exception {
        long id = newTransaction(categorized());
        String path = "/api/transactions/" + id;

        assertThat(recorded("PUT", path, "{\"budgetItemId\":" + otherItemId + "}"))
                .containsExactly("TRANSACTION_RECATEGORIZED");
        assertThat(recorded("PUT", path, "{\"sectionId\":" + otherSectionId + "}"))
                .containsExactly("TRANSACTION_RECATEGORIZED");
    }

    @Test
    void ac12_addingAnItemWhenASectionIsAlreadySetIsRecategorized() throws Exception {
        long id = newTransaction(",\"sectionId\":" + sectionId);

        assertThat(recorded("PUT", "/api/transactions/" + id, "{\"budgetItemId\":" + itemId + "}"))
                .containsExactly("TRANSACTION_RECATEGORIZED");
    }

    @Test
    void ac13_amountOnlyAndSameValueWithAnotherScale() throws Exception {
        long id = newTransaction("");
        String path = "/api/transactions/" + id;

        assertThat(recorded("PUT", path, "{\"amount\":10.0}")).isEmpty();
        assertThat(recorded("PUT", path, "{\"amount\":12.50}")).containsExactly("TRANSACTION_AMOUNT_CHANGED");
    }

    @Test
    void ac14_categoryAndAmountRecordTwoLinesWithTheSameTime() throws Exception {
        long id = newTransaction("");

        assertThat(recorded("PUT", "/api/transactions/" + id, "{\"amount\":12.50" + categorized() + "}"))
                .containsExactlyInAnyOrder("TRANSACTION_CATEGORIZED", "TRANSACTION_AMOUNT_CHANGED");
        assertThat(lines().stream().map(l -> l.substring(0, l.indexOf(" action="))).distinct()).hasSize(1);
    }

    @Test
    void ac15_savingWithoutAChangeRecordsNothing() throws Exception {
        long id = newTransaction(categorized());
        String path = "/api/transactions/" + id;

        assertThat(recorded("PUT", path, transactionBody(categorized()))).isEmpty();
        assertThat(recorded("PUT", path, transactionBody(categorized() + ",\"note\":\"\""))).as("null to empty note")
                .isEmpty();
        assertThat(recorded("PUT", path, "{}")).isEmpty();
    }

    @Test
    void ac16_eachSingleFieldRecordsOnlyItsKind() throws Exception {
        long id = newTransaction("");
        String path = "/api/transactions/" + id;

        assertThat(recorded("PUT", path, "{\"transactionDate\":\"" + year + "-01-06\"}"))
                .containsExactly("TRANSACTION_DATE_CHANGED");
        assertThat(recorded("PUT", path, "{\"merchant\":\"Other\"}"))
                .containsExactly("TRANSACTION_MERCHANT_CHANGED");
        assertThat(recorded("PUT", path, "{\"note\":\"hello\"}")).containsExactly("TRANSACTION_NOTE_CHANGED");
        assertThat(recorded("PUT", path, "{\"type\":\"INCOME\"}")).containsExactly("TRANSACTION_TYPE_CHANGED");
    }

    // ---- AC-17, AC-20 to AC-22 ----

    @Test
    void ac17_eachItemSettingRecordsOnlyItsKindAndSameValueRecordsNothing() throws Exception {
        String path = "/api/items/" + itemId;

        assertThat(recorded("PUT", path, "{\"name\":\"Kibble\"}")).containsExactly("ITEM_RENAMED");
        assertThat(recorded("PUT", path, "{\"name\":\"Kibble\"}")).isEmpty();
        assertThat(recorded("PUT", path, "{\"plannedAmount\":100}")).isEmpty();
        assertThat(recorded("PUT", path, "{\"plannedAmount\":150}"))
                .containsExactly("ITEM_PLANNED_AMOUNT_CHANGED");
        assertThat(recorded("PUT", path, "{\"isExcludedFromBudget\":true}"))
                .containsExactly("ITEM_EXCLUSION_CHANGED");
        assertThat(recorded("PUT", path, "{\"isExcludedFromBudget\":true}")).isEmpty();
        assertThat(recorded("PUT", path, "{\"isKeyItem\":true}")).containsExactly("ITEM_KEY_CHANGED");
        assertThat(recorded("PUT", path, "{\"isKeyItem\":true}")).isEmpty();
        assertThat(recorded("PUT", path, "{\"actualAmount\":55}")).isEmpty();
    }

    @Test
    void ac20_ac22_quickPlannedAmountSavesCountOncePerItem() throws Exception {
        clear();
        ok("PUT", "/api/items/" + itemId, "{\"plannedAmount\":1}");
        ok("PUT", "/api/items/" + itemId, "{\"plannedAmount\":2}");
        ok("PUT", "/api/items/" + otherItemId, "{\"plannedAmount\":3}");

        assertThat(codes()).containsExactly("ITEM_PLANNED_AMOUNT_CHANGED", "ITEM_PLANNED_AMOUNT_CHANGED");
    }

    // ---- AC-18 ----

    @Test
    void ac18_savingsAccountChanges() throws Exception {
        long account = newAccount();
        String path = "/api/savings/accounts/" + account;
        String name = "Bank " + year;

        assertThat(recorded("PUT", path, "{\"name\":\"" + name
                + "\",\"balance\":10000,\"asOfDate\":\"2020-01-01\"}")).isEmpty();
        assertThat(recorded("PUT", path, "{\"balance\":9000}"))
                .containsExactly("SAVINGS_ACCOUNT_BALANCE_CHANGED");
        assertThat(recorded("PUT", path, "{\"balance\":8000,\"asOfDate\":\"2020-03-01\"}"))
                .containsExactly("SAVINGS_ACCOUNT_BALANCE_CHANGED");
        assertThat(recorded("PUT", path, "{\"name\":\"Renamed\"}"))
                .containsExactly("SAVINGS_ACCOUNT_DETAILS_CHANGED");
        assertThat(recorded("PUT", path, "{\"asOfDate\":\"2020-04-01\"}"))
                .containsExactly("SAVINGS_ACCOUNT_DETAILS_CHANGED");
        assertThat(recorded("PUT", path, "{\"name\":\"Again\",\"balance\":7000}"))
                .containsExactlyInAnyOrder("SAVINGS_ACCOUNT_BALANCE_CHANGED", "SAVINGS_ACCOUNT_DETAILS_CHANGED");
    }

    // ---- AC-19 ----

    @Test
    void ac19_deletingAccountEntries() throws Exception {
        long account = newAccount();
        long plain = ok("POST", "/api/savings/accounts/" + account + "/deposit", money("")).get("id").asLong();
        long linked = ok("POST", "/api/savings/accounts/" + account + "/link-transaction",
                "{\"transactionId\":" + newTransaction("") + ",\"eventType\":\"DEPOSIT\"}").get("id").asLong();

        assertThat(recorded("DELETE", "/api/savings/accounts/events/" + plain, null))
                .containsExactly("ACCOUNT_ENTRY_DELETED");
        assertThat(recorded("DELETE", "/api/savings/accounts/events/" + linked, null))
                .containsExactly("ACCOUNT_UNLINKED");
    }

    @Test
    void ac19_deletingFundEntriesIncludingAReallocationPair() throws Exception {
        newAccount();
        long fund = newFund("NO_GOAL");
        long fund2 = newFund("NO_GOAL");
        long plain = ok("POST", "/api/savings/events/deposit", money(",\"targetFundId\":" + fund))
                .get("id").asLong();
        long linked = ok("POST", "/api/savings/events/link-transaction", "{\"transactionId\":"
                + newTransaction("") + ",\"fundId\":" + fund + ",\"eventType\":\"DEPOSIT_ALLOCATED\"}")
                .get("id").asLong();
        long moved = ok("POST", "/api/savings/events/reallocate", "{\"sourceFundId\":" + fund
                + ",\"destinationFundId\":" + fund2 + ",\"amount\":1.00}").get(0).get("id").asLong();

        assertThat(recorded("DELETE", "/api/savings/events/" + moved, null))
                .containsExactly("FUND_ENTRY_DELETED");
        assertThat(recorded("DELETE", "/api/savings/events/" + linked, null))
                .containsExactly("FUND_UNLINKED");
        assertThat(recorded("DELETE", "/api/savings/events/" + plain, null))
                .containsExactly("FUND_ENTRY_DELETED");
    }
}
