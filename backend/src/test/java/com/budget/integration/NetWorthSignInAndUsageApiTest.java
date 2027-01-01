package com.budget.integration;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.budget.repository.NetWorthItemRepository;
import com.budget.usage.UsageRecorder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** Net worth endpoints with sign-in required (AC-35) and their usage lines (AC-36). */
@SpringBootTest(properties = {
        "budget.auth.local-mode=false",
        "BUDGET_AUTH_GOOGLE_CLIENT_ID=dummy-client-id",
        "BUDGET_AUTH_GOOGLE_CLIENT_SECRET=dummy-client-secret",
        "BUDGET_AUTH_ALLOWED_EMAILS=alex@example.com",
        "spring.datasource.url=jdbc:h2:mem:net-worth-signin;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DEFAULT_NULL_ORDERING=HIGH;NON_KEYWORDS=YEAR,MONTH,VALUE;"
                + "DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NetWorthSignInAndUsageApiTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String LINE =
            "BUDGET_USAGE v1 at=\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z action=";

    @Autowired private MockMvc mvc;
    @Autowired private NetWorthItemRepository items;

    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger(UsageRecorder.class);

    @BeforeEach
    void listen() {
        items.deleteAll();
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void stopListening() {
        logger.detachAppender(appender);
    }

    private static MockHttpServletRequestBuilder build(String method, String path, String body) {
        MockHttpServletRequestBuilder builder = request(HttpMethod.valueOf(method), path);
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return builder;
    }

    private MvcResult signedIn(String method, String path, String body) throws Exception {
        return mvc.perform(build(method, path, body)
                .with(oidcLogin().idToken(t -> t.claim("email", "alex@example.com").claim("email_verified", true)))
                .with(csrf())).andReturn();
    }

    private long addItem() throws Exception {
        MvcResult result = signedIn("POST", "/api/net-worth/items", "{\"name\":\"Secret villa\",\"owed\":false}");
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return JSON.readTree(result.getResponse().getContentAsString()).get("id").asLong();
    }

    private List<String> lines() {
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    private List<String[]> endpoints(long id) {
        return List.of(
                new String[] {"GET", "/api/net-worth", null},
                new String[] {"POST", "/api/net-worth/items", "{\"name\":\"Other\",\"owed\":false}"},
                new String[] {"PUT", "/api/net-worth/items/" + id, "{\"name\":\"Renamed\",\"owed\":true}"},
                new String[] {"DELETE", "/api/net-worth/items/" + id, null},
                new String[] {"PUT", "/api/net-worth/values",
                        "{\"values\":[{\"itemId\":" + id + ",\"date\":\"2024-01-05\",\"amount\":1}]}"});
    }

    private String stored() throws Exception {
        return signedIn("GET", "/api/net-worth", null).getResponse().getContentAsString();
    }

    @Test
    void ac35_signedOutAllFiveReturn401() throws Exception {
        long id = addItem();
        String before = stored();
        appender.list.clear();

        for (String[] e : endpoints(id)) {
            var response = mvc.perform(build(e[0], e[1], e[2]).with(csrf())).andReturn().getResponse();
            assertThat(response.getStatus()).as("%s %s", e[0], e[1]).isEqualTo(401);
        }

        assertThat(stored()).isEqualTo(before);
        assertThat(lines()).isEmpty();
    }

    @Test
    void ac35_signedInWithoutACsrfTokenTheFourChangesReturn403() throws Exception {
        long id = addItem();
        String before = stored();
        appender.list.clear();

        for (String[] e : endpoints(id)) {
            if (e[0].equals("GET")) {
                continue;
            }
            var response = mvc.perform(build(e[0], e[1], e[2])
                    .with(oidcLogin().idToken(t -> t.claim("email", "alex@example.com")))).andReturn().getResponse();
            assertThat(response.getStatus()).as("%s %s", e[0], e[1]).isEqualTo(403);
        }

        assertThat(stored()).isEqualTo(before);
        assertThat(lines()).isEmpty();
    }

    @Test
    void ac36_eachChangeLogsOneLineWithItsCodeAndNothingElse() throws Exception {
        long id = addItem();
        assertThat(lines()).singleElement().asString().matches(LINE + "NET_WORTH_ITEM_ADDED");

        String[][] changes = {
                {"PUT", "/api/net-worth/items/" + id, "{\"name\":\"Secret villa 2\",\"owed\":false}",
                        "NET_WORTH_ITEM_EDITED"},
                // two values in one save are one action
                {"PUT", "/api/net-worth/values", "{\"values\":[{\"itemId\":" + id
                        + ",\"date\":\"2024-01-05\",\"amount\":4731.99},{\"itemId\":" + id
                        + ",\"date\":\"2024-02-05\",\"amount\":8}]}", "NET_WORTH_VALUES_SAVED"},
                {"DELETE", "/api/net-worth/items/" + id, null, "NET_WORTH_ITEM_DELETED"}};
        for (String[] c : changes) {
            appender.list.clear();
            assertThat(signedIn(c[0], c[1], c[2]).getResponse().getStatus()).isBetween(200, 204);
            assertThat(lines()).singleElement().asString().matches(LINE + c[3]);
        }

        appender.list.clear();
        signedIn("GET", "/api/net-worth", null);
        assertThat(lines()).isEmpty();
    }

    @Test
    void ac36_refusedChangesLogNothing() throws Exception {
        long id = addItem();
        appender.list.clear();

        assertThat(signedIn("POST", "/api/net-worth/items", "{\"name\":\"\",\"owed\":false}")
                .getResponse().getStatus()).isEqualTo(400);
        assertThat(signedIn("PUT", "/api/net-worth/items/" + id, "{\"name\":\"A\"}")
                .getResponse().getStatus()).isEqualTo(400);
        assertThat(signedIn("DELETE", "/api/net-worth/items/999999", null).getResponse().getStatus()).isEqualTo(404);
        assertThat(signedIn("PUT", "/api/net-worth/values", "{\"values\":[]}").getResponse().getStatus())
                .isEqualTo(400);
        assertThat(signedIn("PUT", "/api/net-worth/values", "{nope").getResponse().getStatus()).isEqualTo(400);

        assertThat(lines()).isEmpty();
    }
}
