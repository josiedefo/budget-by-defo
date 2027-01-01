package com.budget.integration;

import com.budget.repository.NetWorthItemRepository;
import com.budget.repository.NetWorthValueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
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

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * Refusals, all-or-nothing and simultaneous saves (AC-31 to AC-34). Deliberately not {@code @Transactional}: every
 * request commits or rolls back as in production, on a database private to this class.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:net-worth-save;MODE=PostgreSQL;"
        + "DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;DEFAULT_NULL_ORDERING=HIGH;"
        + "NON_KEYWORDS=YEAR,MONTH,VALUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NetWorthSaveApiTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ITEMS = "/api/net-worth/items";
    private static final String VALUES = "/api/net-worth/values";

    @Autowired private MockMvc mvc;
    @Autowired private NetWorthItemRepository items;
    @Autowired private NetWorthValueRepository values;

    private long home;
    private long loan;
    private String before;

    private record Reply(int status, String body) {
        JsonNode json() {
            return JSON.readTree(body);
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

    private long add(String name, boolean owed) throws Exception {
        Reply reply = send("POST", ITEMS, "{\"name\":\"" + name + "\",\"owed\":" + owed + "}");
        assertThat(reply.status()).as(reply.body()).isEqualTo(200);
        return reply.json().get("id").asLong();
    }

    private static String entry(long itemId, String date, String amount) {
        return "{\"itemId\":" + itemId + ",\"date\":" + (date == null ? "null" : "\"" + date + "\"")
                + ",\"amount\":" + amount + "}";
    }

    private Reply save(String... entries) throws Exception {
        return send("PUT", VALUES, "{\"values\":[" + String.join(",", entries) + "]}");
    }

    private String list() throws Exception {
        return send("GET", "/api/net-worth", null).body();
    }

    @BeforeEach
    void twoItemsWithAValue() throws Exception {
        values.deleteAll();
        items.deleteAll();
        home = add("Home", false);
        loan = add("Loan", true);
        assertThat(save(entry(home, "2024-03-01", "100"), entry(loan, "2024-03-01", "50")).status()).isEqualTo(200);
        before = list();
    }

    private void refused(Reply reply, int status, String field, String message) throws Exception {
        assertThat(reply.status()).as(reply.body()).isEqualTo(status);
        assertThat(reply.json().get(field).asString()).isEqualTo(message);
        assertThat(reply.json().size()).as("body holds only the message").isEqualTo(1);
        assertThat(list()).as("nothing changed").isEqualTo(before);
    }

    // ---- AC-32: every refusal of the API table ----

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "NULL", value = {
            "{\"name\":\"\",\"owed\":false}|Enter a name.",
            "{\"name\":\"   \",\"owed\":false}|Enter a name.",
            "{\"owed\":false}|Enter a name.",
            "{\"name\":null,\"owed\":false}|Enter a name.",
            "{\"name\":\"Boat\"}|Choose own or owe.",
            "{\"name\":\"Boat\",\"owed\":null}|Choose own or owe.",
    })
    void ac32_namesAndSidesRefusedOnAdd(String body, String message) throws Exception {
        refused(send("POST", ITEMS, body), 400, "message", message);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"name\":\" \",\"owed\":false}|Enter a name.",
            "{\"name\":\"House\"}|Choose own or owe.",
            "{\"owed\":true}|Enter a name.",
    })
    void ac32_namesAndSidesRefusedOnEdit(String body, String message) throws Exception {
        refused(send("PUT", ITEMS + "/" + home, body), 400, "message", message);
    }

    @Test
    void ac32_aNameOf101CharactersIsRefusedAnd100Accepted() throws Exception {
        refused(send("POST", ITEMS, "{\"name\":\"" + "x".repeat(101) + "\",\"owed\":false}"), 400, "message",
                "Use at most 100 characters.");
        refused(send("PUT", ITEMS + "/" + home, "{\"name\":\"" + "x".repeat(101) + "\",\"owed\":false}"), 400,
                "message", "Use at most 100 characters.");

        Reply ok = send("POST", ITEMS, "{\"name\":\"  " + "x".repeat(100) + "  \",\"owed\":false}");
        assertThat(ok.status()).isEqualTo(200);
        assertThat(ok.json().get("name").asString()).isEqualTo("x".repeat(100));
    }

    @Test
    void ac32_aUsedNameIsRefusedIgnoringCaseAndOuterSpaces() throws Exception {
        refused(send("POST", ITEMS, "{\"name\":\"Home\",\"owed\":false}"), 400, "message",
                "\"Home\" is already in the list.");
        Reply other = send("POST", ITEMS, "{\"name\":\"  hOmE \",\"owed\":true}");
        assertThat(other.status()).isEqualTo(400);
        assertThat(other.json().get("message").asString()).isEqualToIgnoringCase("\"Home\" is already in the list.");
        Reply rename = send("PUT", ITEMS + "/" + loan, "{\"name\":\"Home\",\"owed\":true}");
        refused(rename, 400, "message", "\"Home\" is already in the list.");
    }

    @Test
    void anItemCanKeepItsNameAndChangeItsSideOrCase() throws Exception {
        Reply reply = send("PUT", ITEMS + "/" + home, "{\"name\":\" HOME \",\"owed\":true}");

        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.json().get("name").asString()).isEqualTo("HOME");
        assertThat(reply.json().get("owed").asBoolean()).isTrue();
        assertThat(reply.json().get("values").size()).isEqualTo(1);
    }

    @Test
    void anAddedItemAnswersWithEmptyValues() throws Exception {
        Reply reply = send("POST", ITEMS, "{\"name\":\"  Boat  \",\"owed\":false}");

        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.json().get("name").asString()).isEqualTo("Boat");
        assertThat(reply.json().get("owed").asBoolean()).isFalse();
        assertThat(reply.json().get("values").isArray()).isTrue();
        assertThat(reply.json().get("values").size()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"values\":[]}", "{}", "{\"values\":null}"})
    void ac32_nothingToSave(String body) throws Exception {
        refused(send("PUT", VALUES, body), 400, "message", "Nothing to save.");
    }

    @Test
    void ac32_moreThan500ValuesAreRefusedAnd500Accepted() throws Exception {
        String[] entries = IntStream.range(0, 501)
                .mapToObj(i -> entry(home, LocalDate.of(1950, 1, 2).plusMonths(i).toString(), "1"))
                .toArray(String[]::new);

        refused(save(entries), 400, "message", "Too many values.");

        assertThat(save(java.util.Arrays.copyOf(entries, 500)).status()).isEqualTo(200);
        assertThat(values.count()).isEqualTo(502);
    }

    @Test
    void ac32_datesMissingBefore1900OrAfterToday() throws Exception {
        for (String date : new String[] {null, "1899-12-31", LocalDate.now().plusDays(1).toString(), "9999-01-01"}) {
            refused(save(entry(home, date, "1")), 400, "message", "Choose a date from 1900 up to today.");
        }
        // also for a delete
        refused(save(entry(home, LocalDate.now().plusDays(1).toString(), "null")), 400, "message",
                "Choose a date from 1900 up to today.");
        assertThat(save(entry(home, LocalDate.now().toString(), "1")).status()).isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "-5", "0.001", "1.234", "10000000000.00", "1e20"})
    void ac32_refusedAmounts(String amount) throws Exception {
        refused(save(entry(home, "2024-05-01", amount)), 400, "message",
                "\"Home\": enter 0 or more, with at most 2 decimals.");
    }

    @Test
    void ac32_twoValuesForOneItemAndDate() throws Exception {
        String message = "\"Home\" has two values for the same date.";
        refused(save(entry(home, "2024-05-01", "1"), entry(home, "2024-05-01", "2")), 400, "message", message);
        refused(save(entry(home, "2024-01-01", "1"), entry(home, "2023-12-31", "2")), 400, "message", message);
        refused(save(entry(home, "2023-12-31", "1"), entry(home, "2024-01-01", "null")), 400, "message", message);
        refused(save(entry(home, "2024-03-01", "null"), entry(home, "2024-03-01", "null")), 400, "message", message);
        assertThat(save(entry(home, "2024-05-01", "1"), entry(loan, "2024-05-01", "2")).status()).isEqualTo(200);
    }

    @Test
    void ac32_unknownItemIs404() throws Exception {
        refused(save(entry(987654, "2024-05-01", "1")), 404, "error", "Net worth item not found: 987654");
        refused(send("PUT", ITEMS + "/987654", "{\"name\":\"A\",\"owed\":false}"), 404, "error",
                "Net worth item not found: 987654");
        refused(send("DELETE", ITEMS + "/987654", null), 404, "error", "Net worth item not found: 987654");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{nope", "{\"values\":[{\"itemId\":1,\"date\":\"2024-13-01\",\"amount\":1}]}",
            "{\"values\":[{\"itemId\":1,\"date\":\"yesterday\",\"amount\":1}]}",
            "{\"values\":[{\"itemId\":1,\"date\":\"2024-01-05\",\"amount\":\"abc\"}]}"})
    void ac32_unreadableJsonOrDateIs400(String body) throws Exception {
        assertThat(send("PUT", VALUES, body).status()).isEqualTo(400);
        assertThat(list()).isEqualTo(before);
    }

    // ---- AC-31: all or nothing ----

    @Test
    void ac31_oneInvalidEntryOfThreeStoresNothing() throws Exception {
        String good1 = entry(home, "2024-05-01", "1");
        String good2 = entry(loan, "2024-03-01", "null"); // would delete a stored value
        String good3 = entry(home, "2024-03-01", "999"); // would replace a stored value

        assertThat(save(good1, good2, entry(loan, "2024-05-01", "-1")).status()).isEqualTo(400);
        assertThat(list()).isEqualTo(before);
        assertThat(save(good1, good2, entry(987654, "2024-05-01", "1")).status()).isEqualTo(404);
        assertThat(list()).isEqualTo(before);
        assertThat(save(good3, good2, entry(loan, "1800-05-01", "1")).status()).isEqualTo(400);
        assertThat(list()).isEqualTo(before);
    }

    @Test
    void ac34_aSaveForAnItemDeletedByAnotherPersonStoresNothing() throws Exception {
        assertThat(send("DELETE", ITEMS + "/" + loan, null).status()).isEqualTo(204);
        before = list();

        refused(save(entry(home, "2024-05-01", "1"), entry(loan, "2024-05-01", "2")), 404, "error",
                "Net worth item not found: " + loan);
    }

    @Test
    void deletingAnItemDeletesItsValues() throws Exception {
        assertThat(values.count()).isEqualTo(2);

        assertThat(send("DELETE", ITEMS + "/" + home, null).status()).isEqualTo(204);

        assertThat(values.findAll()).extracting(v -> v.getItemId()).containsExactly(loan);
    }

    @Test
    void nullForADateWithoutAValueDoesNothing_andValuesNotSentAreKept() throws Exception {
        assertThat(save(entry(home, "2020-01-05", "null")).status()).isEqualTo(200);
        assertThat(list()).isEqualTo(before);

        assertThat(save(entry(home, "2024-05-01", "7")).status()).isEqualTo(200);
        assertThat(values.count()).isEqualTo(3);
    }

    @Test
    void theSameAmountSavedAgainIsAccepted() throws Exception {
        assertThat(save(entry(home, "2024-03-01", "100.00")).status()).isEqualTo(200);
        assertThat(list()).isEqualTo(before);
    }

    // ---- AC-33: simultaneous saves ----

    private List<Reply> together(List<String[]> saves) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(saves.size());
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Reply>> running = new ArrayList<>();
            for (String[] entries : saves) {
                running.add(pool.submit(() -> {
                    go.await();
                    return save(entries);
                }));
            }
            go.countDown();
            List<Reply> replies = new ArrayList<>();
            for (Future<Reply> future : running) {
                replies.add(future.get());
            }
            return replies;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void ac33_simultaneousSavesOfTheSameNewValueLeaveOneValueAndNoError() throws Exception {
        for (int round = 0; round < 40; round++) {
            String date = LocalDate.of(2010, 1, 2).plusDays(round).toString();
            List<Reply> replies = together(List.of(
                    new String[] {entry(home, date, "11")}, new String[] {entry(home, date, "22")},
                    new String[] {entry(home, date, "33")}, new String[] {entry(home, date, "44")}));

            assertThat(replies).extracting(Reply::status)
                    .as("round %s: %s", round, replies).containsOnly(200);
            assertThat(values.findByItemIdOrderByValueDateAsc(home).stream()
                    .filter(v -> v.getValueDate().toString().equals(date))).hasSize(1);
        }
    }

    @Test
    void ac33_simultaneousSavesOfOverlappingItemsDoNotFail() throws Exception {
        for (int round = 0; round < 20; round++) {
            String date = LocalDate.of(2012, 1, 2).plusDays(round).toString();
            List<Reply> replies = together(List.of(
                    new String[] {entry(home, date, "1"), entry(loan, date, "1")},
                    new String[] {entry(loan, date, "2"), entry(home, date, "2")}));

            assertThat(replies).extracting(Reply::status).as("round %s: %s", round, replies).containsOnly(200);
            var stored = values.findByItemIdIn(List.of(home, loan)).stream()
                    .filter(v -> v.getValueDate().toString().equals(date))
                    .map(v -> v.getAmount().toPlainString())
                    .collect(Collectors.toList());
            // one of the two saves wins for both items
            assertThat(stored).hasSize(2).containsOnly(stored.get(0));
        }
    }

    @Test
    void ac33_differentItemsAreBothKept_andTheLastSaveWins() throws Exception {
        assertThat(save(entry(home, "2024-07-01", "1")).status()).isEqualTo(200);
        assertThat(save(entry(loan, "2024-07-01", "2")).status()).isEqualTo(200);
        assertThat(save(entry(home, "2024-07-01", "3")).status()).isEqualTo(200);

        assertThat(values.findByItemIdIn(List.of(home, loan)).stream()
                .filter(v -> v.getValueDate().toString().equals("2024-07-01"))
                .map(v -> v.getItemId() + "=" + v.getAmount().toPlainString()))
                .containsExactlyInAnyOrder(home + "=3.00", loan + "=2.00");
    }
}
