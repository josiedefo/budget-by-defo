package com.budget.integration;

import com.budget.BudgetApplication;
import com.budget.integration.SignInTestSupport.Browser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static com.budget.integration.SignInTestSupport.TWO_PEOPLE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/** Household sign-in: AC-20, 22-25. */
@ExtendWith(OutputCaptureExtension.class)
class SignInLocalAndStartupIntegrationTest {

    private static final String LOCAL = "budget.auth.local-mode=true";

    /** Local mode, with all three sign-in settings blank. */
    private static ConfigurableApplicationContext startLocal(String db, String... extra) {
        List<String> args = new ArrayList<>(List.of(LOCAL, "BUDGET_AUTH_GOOGLE_CLIENT_ID=",
                "BUDGET_AUTH_GOOGLE_CLIENT_SECRET="));
        args.addAll(List.of(extra));
        return SignInTestSupport.start(db, "", args.toArray(String[]::new));
    }

    private static String listenAddress(ConfigurableApplicationContext ctx) {
        TomcatWebServer server = (TomcatWebServer) ((WebServerApplicationContext) ctx).getWebServer();
        Object address = server.getTomcat().getConnector().getProperty("address");
        return address == null ? null
                : address instanceof InetAddress inet ? inet.getHostAddress() : address.toString();
    }

    // ---- AC-20 ----

    @Test
    void ac20_localModeNeedsNoSettingsAndAsksForNoSignIn() {
        try (var ctx = startLocal("local-basic")) {
            Browser browser = new Browser(ctx);
            JsonNode status = new ObjectMapper().readTree(browser.get("/api/auth/status").body());
            assertThat(status.get("signInRequired").asBoolean()).isFalse();
            assertThat(status.get("signedIn").asBoolean()).isTrue();
            assertThat(browser.get("/api/savings/accounts").status()).isEqualTo(200);
            // No sign-in and no CSRF token.
            assertThat(browser.send("POST", "/api/transactions", "{\"type\":\"EXPENSE\","
                    + "\"transactionDate\":\"2032-06-05\",\"merchant\":\"Local\",\"amount\":1}").status())
                    .isEqualTo(200);
            assertThat(browser.cookies).isEmpty();
            assertThat(browser.get("/api/auth/login/google").status()).isEqualTo(404);
            assertThat(browser.get("/api/auth/callback/google?code=a&state=b").status()).isEqualTo(404);
            assertThat(browser.send("POST", "/api/auth/logout", null).status()).isEqualTo(404);
        }
    }

    // ---- AC-9 ----

    @Test
    void ac9_publicUrlSettingIsUsedForTheCallbackWithoutItsTrailingSlash() {
        try (var ctx = SignInTestSupport.start("public-url", TWO_PEOPLE,
                "BUDGET_AUTH_PUBLIC_URL=https://budget.example.com/")) {
            var sent = SignInTestSupport.query(new Browser(ctx).startSignIn());
            assertThat(sent.get("redirect_uri"))
                    .isEqualTo("https://budget.example.com/api/auth/callback/google");
        }
    }

    // ---- AC-23 ----

    private static String startupFailure(String db, CapturedOutput output, String id, String secret, String emails) {
        Throwable failure = catchThrowable(() -> SignInTestSupport.start(db, emails,
                "BUDGET_AUTH_GOOGLE_CLIENT_ID=" + id, "BUDGET_AUTH_GOOGLE_CLIENT_SECRET=" + secret).close());
        assertThat(failure).as("the app must not start").isNotNull();
        Throwable root = failure;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        return root.getMessage();
    }

    @Test
    void ac23_allThreeMissingAreAllNamed(CapturedOutput output) {
        String message = startupFailure("startup-none", output, "", "", "");
        assertThat(message).contains("BUDGET_AUTH_GOOGLE_CLIENT_ID", "BUDGET_AUTH_GOOGLE_CLIENT_SECRET",
                "BUDGET_AUTH_ALLOWED_EMAILS");
    }

    @Test
    void ac23_oneBlankSettingIsNamedAlone_andNoValueIsPrinted(CapturedOutput output) {
        String message = startupFailure("startup-id", output, "   ", "SECRET-VALUE-9131",
                "private.person@example.com");
        assertThat(message).contains("BUDGET_AUTH_GOOGLE_CLIENT_ID")
                .doesNotContain("BUDGET_AUTH_GOOGLE_CLIENT_SECRET", "BUDGET_AUTH_ALLOWED_EMAILS");

        message = startupFailure("startup-secret", output, "CLIENT-VALUE-7710", "",
                "private.person@example.com");
        assertThat(message).contains("BUDGET_AUTH_GOOGLE_CLIENT_SECRET")
                .doesNotContain("BUDGET_AUTH_GOOGLE_CLIENT_ID", "BUDGET_AUTH_ALLOWED_EMAILS");

        assertThat(output.getAll())
                .doesNotContain("SECRET-VALUE-9131", "CLIENT-VALUE-7710", "private.person@example.com");
    }

    @Test
    void ac23_listWithNoAtSignStopsStartup_andIsNotPrinted(CapturedOutput output) {
        for (String list : new String[]{"not-an-email-4471, other-4471", " , ,", "   "}) {
            String message = startupFailure("startup-list" + list.length(), output,
                    "CLIENT-VALUE-7710", "SECRET-VALUE-9131", list);
            assertThat(message).contains("BUDGET_AUTH_ALLOWED_EMAILS");
        }
        assertThat(output.getAll()).doesNotContain("4471", "SECRET-VALUE-9131", "CLIENT-VALUE-7710");
    }

    // ---- AC-22 ----

    /** Starts as the packaged jar would: without the system property that Maven sets. */
    private static ConfigurableApplicationContext startAsPackaged(String... args) {
        String mavenProperty = System.clearProperty("budget.auth.local-mode");
        try {
            return new SpringApplicationBuilder(BudgetApplication.class, SignInTestSupport.FakeGoogle.class)
                    .run(args);
        } finally {
            if (mavenProperty != null) {
                System.setProperty("budget.auth.local-mode", mavenProperty);
            }
        }
    }

    private static String[] packagedArgs(String db, String profile, String... extra) {
        List<String> args = new ArrayList<>(List.of(
                // Overrides the Postgres or Neon settings of the profile, so only H2 is touched.
                "--spring.datasource.url=" + SignInTestSupport.h2Url(db) + ";IGNORE_UNKNOWN_SETTINGS=TRUE",
                "--spring.datasource.driver-class-name=org.h2.Driver",
                "--spring.datasource.username=sa",
                "--spring.datasource.password=",
                "--spring.jpa.hibernate.ddl-auto=none",
                "--server.port=0"));
        if (profile != null) {
            args.add("--spring.profiles.active=" + profile);
        }
        args.addAll(List.of(extra));
        return args.toArray(String[]::new);
    }

    @Test
    void ac22_withoutLocalModeSignInIsRequiredUnderAnyProfileOrNone() {
        assertThat(System.getenv("BUDGET_AUTH_LOCAL_MODE")).as("precondition").isNull();
        for (String profile : new String[]{null, "neon", "made-up"}) {
            String db = "packaged-" + profile;
            try (var ctx = startAsPackaged(packagedArgs(db, profile,
                    "--BUDGET_AUTH_GOOGLE_CLIENT_ID=dummy-client-id",
                    "--BUDGET_AUTH_GOOGLE_CLIENT_SECRET=dummy-client-secret",
                    "--BUDGET_AUTH_ALLOWED_EMAILS=" + TWO_PEOPLE))) {
                assertThat(new Browser(ctx).get("/api/savings/accounts").status()).as(profile).isEqualTo(401);
                assertThat(listenAddress(ctx)).as("not limited to this computer").isNull();
            }
        }
    }

    @Test
    void ac22_withoutLocalModeOrSettingsTheAppDoesNotStart() {
        Throwable failure = catchThrowable(() -> startAsPackaged(packagedArgs("packaged-bare", null,
                "--BUDGET_AUTH_GOOGLE_CLIENT_ID=", "--BUDGET_AUTH_GOOGLE_CLIENT_SECRET=",
                "--BUDGET_AUTH_ALLOWED_EMAILS=")).close());
        assertThat(failure).isNotNull().hasStackTraceContaining("BUDGET_AUTH_ALLOWED_EMAILS");
    }

    // ---- AC-24 ----

    @Test
    void ac24_localModeListensOnLoopbackOnlyEvenIfServerAddressSaysOtherwise() {
        try (var ctx = startLocal("local-bind", "server.address=0.0.0.0")) {
            assertThat(listenAddress(ctx)).isEqualTo("127.0.0.1");
        }
    }

    @Test
    void ac24_anExplicitLocalBindAddressIsUsed() {
        try (var ctx = startLocal("local-bind-all", "BUDGET_AUTH_LOCAL_BIND_ADDRESS=0.0.0.0")) {
            assertThat(listenAddress(ctx)).isEqualTo("0.0.0.0");
        }
    }

    // ---- AC-25 ----

    private static int rawStatus(int port, String method, String path, String... headers) throws IOException {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(10_000);
            StringBuilder request = new StringBuilder(method + " " + path + " HTTP/1.1\r\n");
            for (String header : headers) {
                request.append(header).append("\r\n");
            }
            request.append("Content-Length: 0\r\nConnection: close\r\n\r\n");
            socket.getOutputStream().write(request.toString().getBytes(StandardCharsets.US_ASCII));
            String reply = new String(socket.getInputStream().readAllBytes(), StandardCharsets.ISO_8859_1);
            return Integer.parseInt(reply.split(" ", 3)[1]);
        }
    }

    @Test
    void ac25_localModeRefusesEveryPathForAForeignHostName() throws IOException {
        try (var ctx = startLocal("local-host")) {
            int port = SignInTestSupport.port(ctx);
            for (String path : new String[]{"/", "/api/auth/status", "/api/savings/accounts", "/actuator/health",
                    "/cache-probe.js", "/budget/2032/1", "/no-such-path"}) {
                assertThat(rawStatus(port, "GET", path, "Host: budget.example.com")).as(path).isEqualTo(403);
            }
            assertThat(rawStatus(port, "POST", "/api/transactions", "Host: budget.example.com")).isEqualTo(403);
            for (String host : new String[]{"localhost.example.com", "127.0.0.1.example.com", "192.168.1.20:8080",
                    "0.0.0.0"}) {
                assertThat(rawStatus(port, "GET", "/api/savings/accounts", "Host: " + host))
                        .as(host).isEqualTo(403);
            }
        }
    }

    @Test
    void ac25_localNamesAreAccepted() throws IOException {
        try (var ctx = startLocal("local-names")) {
            int port = SignInTestSupport.port(ctx);
            for (String host : new String[]{"localhost", "localhost:5173", "LOCALHOST:8080", "127.0.0.1",
                    "127.0.0.1:8080", "[::1]", "[::1]:8080"}) {
                assertThat(rawStatus(port, "GET", "/api/savings/accounts", "Host: " + host))
                        .as(host).isEqualTo(200);
            }
        }
    }

    @Test
    void ac25_forwardedHeadersCannotFakeALocalHost() throws IOException {
        try (var ctx = startLocal("local-forwarded")) {
            int port = SignInTestSupport.port(ctx);
            assertThat(rawStatus(port, "GET", "/api/savings/accounts",
                    "Host: budget.example.com", "X-Forwarded-Host: localhost")).isEqualTo(403);
            assertThat(rawStatus(port, "GET", "/api/savings/accounts",
                    "Host: budget.example.com", "Forwarded: host=localhost")).isEqualTo(403);
            assertThat(rawStatus(port, "GET", "/api/savings/accounts",
                    "Host: localhost", "X-Forwarded-Host: budget.example.com")).isEqualTo(403);
        }
    }
}
