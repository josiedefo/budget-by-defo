package com.budget.integration;

import com.budget.integration.SignInTestSupport.Browser;
import com.budget.integration.SignInTestSupport.Reply;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static com.budget.integration.SignInTestSupport.SESSION_COOKIE;
import static org.assertj.core.api.Assertions.assertThat;

/** Household sign-in: AC-1, 3-7, 9-12, 14, 15, 17, 19, 26. */
class SignInAccessIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final long DAY = 24L * 60 * 60 * 1000;

    private static ConfigurableApplicationContext ctx;

    @BeforeAll
    static void startApp() {
        SignInTestSupport.blockOutsideHttps();
        // The list holds spaces around alex, for AC-4.
        ctx = SignInTestSupport.start("signin-access", " alex@example.com ,sam@example.com");
    }

    @AfterAll
    static void stopApp() {
        if (ctx != null) {
            ctx.close();
        }
        SignInTestSupport.unblockOutsideHttps();
    }

    private static int sessions() {
        return SignInTestSupport.count(ctx, "spring_session");
    }

    private static void clearSessions() {
        SignInTestSupport.jdbc(ctx).update("delete from spring_session");
    }

    private static List<Integer> dataCounts() {
        return List.of("budget", "section", "budget_item", "transaction", "savings_account", "savings_fund",
                        "plan", "subscription", "salary").stream()
                .map(t -> SignInTestSupport.count(ctx, t.equals("transaction") ? "\"transaction\"" : t))
                .toList();
    }

    private static String newTransaction(String merchant) {
        return "{\"type\":\"EXPENSE\",\"transactionDate\":\"2032-06-05\",\"merchant\":\"" + merchant
                + "\",\"amount\":12.50}";
    }

    // ---- AC-1 ----

    @Test
    void ac1_everyApiEndpointOutsideAuthRefusesSignedOutRequestsAndChangesNothing() {
        RequestMappingHandlerMapping mapping =
                ctx.getBean("requestMappingHandlerMapping", RequestMappingHandlerMapping.class);
        List<String> wrong = new ArrayList<>();
        List<Integer> before = dataCounts();
        clearSessions();
        Browser browser = new Browser(ctx);
        int checked = 0;

        for (RequestMappingInfo info : mapping.getHandlerMethods().keySet()) {
            for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
                if (!pattern.startsWith("/api/") || pattern.startsWith("/api/auth/")) {
                    continue;
                }
                Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
                for (RequestMethod method : methods) {
                    // GET /api/budgets/{year}/{month} creates a budget if it gets through.
                    String path = pattern.replace("{year}", "2033").replaceAll("\\{[^}]+}", "1");
                    Reply reply = method == RequestMethod.GET
                            ? browser.get(path)
                            : browser.write(method.name(), path, "{}");
                    checked++;
                    if (reply.status() != 401 || !reply.body().equals("{\"message\":\"Please sign in.\"}")) {
                        wrong.add(method + " " + path + " -> " + reply.status() + " " + reply.body());
                    }
                }
            }
        }

        assertThat(checked).isGreaterThan(60);
        assertThat(wrong).isEmpty();
        assertThat(dataCounts()).isEqualTo(before);
        assertThat(sessions()).as("refused requests create no sessions").isZero();
    }

    @Test
    void ac1_specExamplesAndAWellFormedPostWithValidCsrfTokenAreRefused() {
        Browser browser = new Browser(ctx);
        assertThat(browser.get("/api/savings/accounts").status()).isEqualTo(401);
        int before = dataCounts().get(3);
        Reply reply = browser.write("POST", "/api/transactions", newTransaction("Refused"));
        assertThat(reply.status()).isEqualTo(401);
        assertThat(dataCounts().get(3)).isEqualTo(before);
        assertThat(browser.get("/api/does-not-exist").status()).isEqualTo(401);
        assertThat(browser.send("GET", "/api/savings/accounts", null,
                "Authorization", "Basic dXNlcjpwYXNz").status()).isEqualTo(401);
    }

    @Test
    void statusWhenSignedOut_is200_requiresSignIn_setsCsrfCookie_andNoSession() {
        clearSessions();
        Browser browser = new Browser(ctx);
        Reply reply = browser.get("/api/auth/status");
        assertThat(reply.status()).isEqualTo(200);
        JsonNode body = JSON.readTree(reply.body());
        assertThat(body.get("signInRequired").asBoolean()).isTrue();
        assertThat(body.get("signedIn").asBoolean()).isFalse();
        assertThat(browser.cookies).containsKey("XSRF-TOKEN").doesNotContainKey(SESSION_COOKIE);
        assertThat(sessions()).isZero();
    }

    // ---- AC-9 ----

    @Test
    void ac9_redirectToGoogleAsksForAccountChooserAndTheCallbackAddress() {
        String location = new Browser(ctx).startSignIn();
        assertThat(location).startsWith("https://accounts.google.com/");
        var sent = SignInTestSupport.query(location);
        assertThat(sent.get("prompt")).isEqualTo("select_account");
        assertThat(sent.get("redirect_uri")).endsWith("/api/auth/callback/google");
        assertThat(sent.get("scope").split(" ")).containsExactlyInAnyOrder("openid", "email");
        assertThat(sent.get("client_id")).isEqualTo(SignInTestSupport.CLIENT_ID);
        assertThat(sent).containsKeys("state", "nonce", "code_challenge");
    }

    @Test
    void ac9_redirectUriIsPublicHttpsAddressBehindAProxy() {
        Browser browser = new Browser(ctx);
        Reply reply = browser.send("GET", "/api/auth/login/google", null,
                "X-Forwarded-Proto", "https", "X-Forwarded-Host", "budget.example.com");
        assertThat(SignInTestSupport.query(reply.header("location")).get("redirect_uri"))
                .isEqualTo("https://budget.example.com/api/auth/callback/google");
    }

    @Test
    void unfinishedSignInSessionLastsOnlyTenMinutes() {
        clearSessions();
        new Browser(ctx).startSignIn();
        assertThat(SignInTestSupport.jdbc(ctx)
                .queryForList("select max_inactive_interval from spring_session", Integer.class))
                .containsExactly(600);
    }

    // ---- AC-3, AC-4, AC-17 ----

    @Test
    void ac3_allowedVerifiedEmailIsRedirectedHomeAndApiRequestsSucceed() {
        Browser browser = new Browser(ctx);
        Reply reply = browser.signInWith("alex@example.com", true);
        assertThat(reply.status()).isEqualTo(302);
        assertThat(reply.redirectTarget()).isEqualTo("/");
        assertThat(browser.get("/api/savings/accounts").status()).isEqualTo(200);
        assertThat(browser.get("/api/budgets/2032/5").status()).isEqualTo(200);
        JsonNode status = JSON.readTree(browser.get("/api/auth/status").body());
        assertThat(status.get("signInRequired").asBoolean()).isTrue();
        assertThat(status.get("signedIn").asBoolean()).isTrue();
        assertThat(browser.write("POST", "/api/transactions", newTransaction("After sign-in")).status())
                .isEqualTo(200);
    }

    @Test
    void signInGivesANewThirtyDaySessionAndStoresNoGoogleAccessToken() {
        clearSessions();
        Browser browser = new Browser(ctx);
        browser.startSignIn();
        String beforeSignIn = browser.cookies.get(SESSION_COOKIE);
        browser.signedIn("alex@example.com");
        assertThat(browser.cookies.get(SESSION_COOKIE)).isNotEqualTo(beforeSignIn);
        assertThat(SignInTestSupport.jdbc(ctx)
                .queryForList("select max_inactive_interval from spring_session", Integer.class))
                .containsExactly(30 * 24 * 60 * 60);
        List<String> attributes = SignInTestSupport.jdbc(ctx).query(
                "select attribute_bytes from spring_session_attributes",
                (rs, i) -> new String(rs.getBytes(1), StandardCharsets.ISO_8859_1));
        assertThat(attributes).isNotEmpty()
                .noneMatch(bytes -> bytes.contains("fake-google-access-token"));
    }

    @Test
    void ac4_capitalsAndSurroundingSpacesAreIgnored() {
        Browser browser = new Browser(ctx);
        Reply reply = browser.signInWith("Alex@Example.com", true);
        assertThat(reply.redirectTarget()).isEqualTo("/");
        assertThat(browser.get("/api/savings/accounts").status()).isEqualTo(200);
    }

    @Test
    void ac17_sessionCookieIsHttpOnlySecureLaxOnRootPath() {
        Browser browser = new Browser(ctx);
        Reply reply = browser.signInWith("alex@example.com", true);
        String cookie = reply.setCookie(SESSION_COOKIE);
        assertThat(cookie).isNotNull();
        assertThat(cookie.split("; ")).contains("HttpOnly", "Secure", "SameSite=Lax", "Path=/");
    }

    // ---- AC-5, AC-6, AC-7 ----

    private void assertRefused(Reply reply, Browser browser, String reason) {
        assertThat(reply.status()).isEqualTo(302);
        assertThat(reply.redirectTarget()).isEqualTo("/?signin=" + reason);
        assertThat(browser.get("/api/savings/accounts").status()).isEqualTo(401);
        assertThat(JSON.readTree(browser.get("/api/auth/status").body()).get("signedIn").asBoolean()).isFalse();
        assertThat(sessions()).as("no session is left behind").isZero();
    }

    @Test
    void ac5_emailNotOnTheListIsDenied() {
        for (String email : new String[]{"other@example.com", "alex@example.co", "xalex@example.com",
                "alex@example.com.evil.example"}) {
            clearSessions();
            Browser browser = new Browser(ctx);
            assertRefused(browser.signInWith(email, true), browser, "denied");
        }
    }

    @Test
    void ac5_missingEmailClaimIsDenied() {
        clearSessions();
        Browser browser = new Browser(ctx);
        assertRefused(browser.signInWith(null, true), browser, "denied");
    }

    @Test
    void ac6_allowedEmailThatIsUnverifiedOrHasNoVerifiedClaimIsDenied() {
        for (Object verified : new Object[]{false, "false", null}) {
            clearSessions();
            Browser browser = new Browser(ctx);
            assertRefused(browser.signInWith("alex@example.com", verified), browser, "denied");
        }
    }

    @Test
    void ac7_cancellingAtGoogleRedirectsToFailed() {
        clearSessions();
        Browser browser = new Browser(ctx);
        String state = SignInTestSupport.query(browser.startSignIn()).get("state");
        Reply reply = browser.get("/api/auth/callback/google?error=access_denied&state="
                + java.net.URLEncoder.encode(state, StandardCharsets.UTF_8));
        assertRefused(reply, browser, "failed");
    }

    @Test
    void ac7_callbackWithUnknownStateOrNoParametersRedirectsToFailed() {
        for (String query : new String[]{"?code=abc&state=made-up", ""}) {
            clearSessions();
            Browser browser = new Browser(ctx);
            browser.startSignIn();
            assertRefused(browser.get("/api/auth/callback/google" + query), browser, "failed");
        }
    }

    @Test
    void ac7_tokenStepFailureRedirectsToFailed() {
        clearSessions();
        Browser browser = new Browser(ctx);
        String state = SignInTestSupport.query(browser.startSignIn()).get("state");
        // A code the fake Google has no claims for makes reading the ID token blow up.
        Reply reply = browser.get("/api/auth/callback/google?code=unknown&state="
                + java.net.URLEncoder.encode(state, StandardCharsets.UTF_8));
        assertThat(reply.status()).isEqualTo(302);
        assertThat(reply.redirectTarget()).isEqualTo("/?signin=failed");
    }

    // ---- AC-10 ----

    @Test
    void ac10_secondPersonSeesAndEditsWhatTheFirstAdded() {
        Browser alex = new Browser(ctx).signedIn("alex@example.com");
        Browser sam = new Browser(ctx).signedIn("sam@example.com");

        Reply created = alex.write("POST", "/api/transactions", newTransaction("Shared shop"));
        assertThat(created.status()).isEqualTo(200);
        long id = JSON.readTree(created.body()).get("id").asLong();

        assertThat(sam.get("/api/transactions/" + id).body()).contains("Shared shop");
        Reply edited = sam.write("PUT", "/api/transactions/" + id, newTransaction("Edited by Sam"));
        assertThat(edited.status()).isEqualTo(200);
        assertThat(alex.get("/api/transactions/" + id).body()).contains("Edited by Sam");
    }

    // ---- AC-11, AC-12 ----

    private static void lastUsed(long millisAgo) {
        long lastAccess = System.currentTimeMillis() - millisAgo;
        SignInTestSupport.jdbc(ctx).update(
                "update spring_session set last_access_time = ?, expiry_time = ? + cast(max_inactive_interval as bigint) * 1000",
                lastAccess, lastAccess);
    }

    @Test
    void ac11_sessionLastUsed29DaysAgoWorksAndItsThirtyDaysStartAgain() {
        clearSessions();
        Browser browser = new Browser(ctx).signedIn("alex@example.com");
        lastUsed(29 * DAY);
        long requestedAt = System.currentTimeMillis();
        assertThat(browser.get("/api/savings/accounts").status()).isEqualTo(200);
        Long expiry = SignInTestSupport.jdbc(ctx)
                .queryForObject("select expiry_time from spring_session", Long.class);
        assertThat(expiry).isBetween(requestedAt + 30 * DAY - 5_000, System.currentTimeMillis() + 30 * DAY);
    }

    @Test
    void ac12_sessionLastUsedMoreThan30DaysAgoIsRefused() {
        clearSessions();
        Browser browser = new Browser(ctx).signedIn("alex@example.com");
        lastUsed(30 * DAY + 60_000);
        assertThat(browser.get("/api/savings/accounts").status()).isEqualTo(401);
    }

    // ---- AC-14 ----

    @Test
    void ac14_statusSetsTheSameSessionCookieAgainWithAFreshMaxAge() {
        Browser browser = new Browser(ctx).signedIn("alex@example.com");
        String value = browser.cookies.get(SESSION_COOKIE);
        Reply reply = browser.get("/api/auth/status");
        String cookie = reply.setCookie(SESSION_COOKIE);
        assertThat(cookie).isNotNull();
        assertThat(cookie.split("; ")).contains(SESSION_COOKIE + "=" + value,
                "Max-Age=" + (400 * 24 * 60 * 60), "HttpOnly", "Secure", "SameSite=Lax", "Path=/");
    }

    // ---- AC-15 ----

    @Test
    void ac15_signOutDeletesTheSessionAndTheOldCookieStopsWorking() {
        clearSessions();
        Browser browser = new Browser(ctx).signedIn("alex@example.com");
        String oldCookie = browser.cookies.get(SESSION_COOKIE);
        assertThat(sessions()).isEqualTo(1);

        Reply reply = browser.write("POST", "/api/auth/logout", null);

        assertThat(reply.status()).isEqualTo(204);
        assertThat(sessions()).isZero();
        assertThat(browser.cookies).doesNotContainKey(SESSION_COOKIE);
        browser.cookies.put(SESSION_COOKIE, oldCookie);
        assertThat(browser.get("/api/savings/accounts").status()).isEqualTo(401);
    }

    @Test
    void logoutWithoutCsrfTokenDoesNotSignOut() {
        Browser browser = new Browser(ctx).signedIn("alex@example.com");
        assertThat(browser.send("POST", "/api/auth/logout", null).status()).isEqualTo(403);
        assertThat(browser.get("/api/savings/accounts").status()).isEqualTo(200);
    }

    // ---- AC-19 ----

    @Test
    void ac19_signedInWritesWithoutAValidCsrfTokenAre403AndChangeNothing() {
        Browser browser = new Browser(ctx).signedIn("alex@example.com");
        Reply created = browser.write("POST", "/api/transactions", newTransaction("Keep me"));
        long id = JSON.readTree(created.body()).get("id").asLong();
        int before = dataCounts().get(3);

        List<Reply> replies = List.of(
                browser.send("POST", "/api/transactions", newTransaction("No token")),
                browser.send("PUT", "/api/transactions/" + id, newTransaction("Changed")),
                browser.send("DELETE", "/api/transactions/" + id, null),
                browser.send("POST", "/api/transactions", newTransaction("Wrong token"), "X-XSRF-TOKEN", "wrong"));

        assertThat(replies).allSatisfy(r -> {
            assertThat(r.status()).isEqualTo(403);
            assertThat(r.body()).isEqualTo("{\"message\":\"Request refused. Please sign in again.\"}");
        });
        assertThat(dataCounts().get(3)).isEqualTo(before);
        assertThat(browser.get("/api/transactions/" + id).body()).contains("Keep me");
        assertThat(browser.write("DELETE", "/api/transactions/" + id, null).status()).isEqualTo(204);
    }

    @Test
    void ac19_signedOutWritesWithoutACsrfTokenAre401() {
        Browser browser = new Browser(ctx);
        for (String method : new String[]{"POST", "PUT", "DELETE"}) {
            Reply reply = browser.send(method, "/api/transactions/1", "{}");
            assertThat(reply.status()).as(method).isEqualTo(401);
            assertThat(reply.body()).isEqualTo("{\"message\":\"Please sign in.\"}");
        }
    }

    // ---- AC-26 ----

    @Test
    void ac26_healthWorksSignedOutAndShowsOnlyTheStatus() {
        Reply reply = new Browser(ctx).get("/actuator/health");
        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.body()).isEqualTo("{\"status\":\"UP\"}");
    }

    @Test
    void ac26_otherActuatorPathsAreRefusedSignedOutAndSignedIn() {
        Browser signedOut = new Browser(ctx);
        Browser signedIn = new Browser(ctx).signedIn("alex@example.com");
        for (String path : new String[]{"/actuator", "/actuator/env", "/actuator/health/db",
                "/actuator/health/liveness"}) {
            assertThat(signedOut.get(path).status()).as(path).isEqualTo(401);
            assertThat(signedIn.get(path).status()).as(path).isEqualTo(403);
        }
        assertThat(signedIn.get("/actuator/health").body()).isEqualTo("{\"status\":\"UP\"}");
    }

    // ---- behaviour affected ----

    @Test
    void staticFilesAreStillSentWithNoCacheRatherThanNoStore() {
        Reply reply = new Browser(ctx).get("/cache-probe.js");
        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.header("cache-control")).contains("no-cache").doesNotContain("no-store");
    }
}
