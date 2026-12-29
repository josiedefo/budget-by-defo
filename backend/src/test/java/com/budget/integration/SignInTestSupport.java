package com.budget.integration;

import com.budget.BudgetApplication;
import com.sun.net.httpserver.HttpServer;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.OAuth2LoginAuthenticationFilter;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;
import java.net.InetSocketAddress;
import java.util.concurrent.Executors;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Runs the real application with sign-in required, on a real port, with only Google's token, key and
 * userinfo steps stubbed. HTTPS is pointed at a dead proxy so that nothing can reach Google or any
 * other outside service.
 */
final class SignInTestSupport {

    static final String CLIENT_ID = "dummy-client-id";
    static final String CLIENT_SECRET = "dummy-client-secret";
    static final String TWO_PEOPLE = "alex@example.com,sam@example.com";
    static final String SESSION_COOKIE = "BUDGET_SESSION";

    /** Claims the fake Google returns, keyed by authorization code. */
    static final Map<String, Map<String, Object>> CLAIMS = new ConcurrentHashMap<>();

    private SignInTestSupport() {
    }

    static void blockOutsideHttps() {
        System.setProperty("https.proxyHost", "127.0.0.1");
        System.setProperty("https.proxyPort", "1");
    }

    static void unblockOutsideHttps() {
        System.clearProperty("https.proxyHost");
        System.clearProperty("https.proxyPort");
    }

    static String h2Url(String name) {
        return "jdbc:h2:mem:" + name + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;NON_KEYWORDS=YEAR,MONTH,VALUE;DB_CLOSE_DELAY=-1";
    }

    /** Sign-in required, with the given allowed list. Later arguments override earlier ones. */
    static ConfigurableApplicationContext start(String db, String allowed, String... extra) {
        Map<String, String> args = new LinkedHashMap<>();
        args.put("spring.profiles.active", "test");
        args.put("spring.datasource.url", h2Url(db));
        args.put("server.port", "0");
        args.put("budget.auth.local-mode", "false");
        args.put("BUDGET_AUTH_GOOGLE_CLIENT_ID", CLIENT_ID);
        args.put("BUDGET_AUTH_GOOGLE_CLIENT_SECRET", CLIENT_SECRET);
        args.put("BUDGET_AUTH_ALLOWED_EMAILS", allowed);
        for (String e : extra) {
            int eq = e.indexOf('=');
            args.put(e.substring(0, eq), e.substring(eq + 1));
        }
        ConfigurableApplicationContext ctx = new SpringApplicationBuilder(BudgetApplication.class, FakeGoogle.class)
                .run(args.entrySet().stream().map(a -> "--" + a.getKey() + "=" + a.getValue())
                        .toArray(String[]::new));
        if (!"true".equals(args.get("budget.auth.local-mode"))) {
            stubUserInfo(ctx);
        }
        return ctx;
    }

    /**
     * Points the userinfo step at a local stand-in. The application builds its Google registration in
     * code with no setting for this, so the address is replaced on the registration it is using.
     */
    private static void stubUserInfo(ConfigurableApplicationContext ctx) {
        OAuth2LoginAuthenticationFilter filter = ctx.getBean(SecurityFilterChain.class).getFilters().stream()
                .filter(OAuth2LoginAuthenticationFilter.class::isInstance)
                .map(OAuth2LoginAuthenticationFilter.class::cast)
                .findFirst().orElseThrow();
        ClientRegistrationRepository clients = (ClientRegistrationRepository)
                ReflectionTestUtils.getField(filter, "clientRegistrationRepository");
        ReflectionTestUtils.setField(clients.findByRegistrationId("google").getProviderDetails()
                .getUserInfoEndpoint(), "uri",
                "http://localhost:" + USER_INFO.getAddress().getPort() + "/userinfo");
    }

    private static final HttpServer USER_INFO = startUserInfoStub();

    private static HttpServer startUserInfoStub() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/userinfo", exchange -> {
                String code = exchange.getRequestHeaders().getFirst("Authorization")
                        .replace("Bearer fake-google-access-token-", "");
                Map<String, Object> claims = new HashMap<>(CLAIMS.get(code));
                claims.remove("nonce");
                byte[] body = new ObjectMapper().writeValueAsBytes(claims);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.setExecutor(Executors.newCachedThreadPool(r -> {
                Thread thread = new Thread(r, "fake-userinfo");
                thread.setDaemon(true);
                return thread;
            }));
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static int port(ConfigurableApplicationContext ctx) {
        return Integer.parseInt(ctx.getEnvironment().getProperty("local.server.port"));
    }

    static JdbcTemplate jdbc(ConfigurableApplicationContext ctx) {
        return ctx.getBean(JdbcTemplate.class);
    }

    static int count(ConfigurableApplicationContext ctx, String table) {
        return jdbc(ctx).queryForObject("select count(*) from " + table, Integer.class);
    }

    static Map<String, String> query(String url) {
        Map<String, String> result = new HashMap<>();
        String raw = URI.create(url).getRawQuery();
        if (raw == null) {
            return result;
        }
        for (String pair : raw.split("&")) {
            String[] kv = pair.split("=", 2);
            result.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8),
                    kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
        }
        return result;
    }

    record Reply(int status, String body, Map<String, List<String>> headers) {
        String header(String name) {
            List<String> values = headers.get(name.toLowerCase());
            return values == null ? null : String.join(", ", values);
        }

        List<String> setCookies() {
            return headers.getOrDefault("set-cookie", List.of());
        }

        String setCookie(String name) {
            return setCookies().stream().filter(c -> c.startsWith(name + "=")).findFirst().orElse(null);
        }

        /** Path and query of the Location header. */
        String redirectTarget() {
            URI uri = URI.create(header("location"));
            return uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
        }
    }

    /** A minimal browser: keeps cookies and, when asked, returns the CSRF token as axios does. */
    static final class Browser {
        private static final HttpClient CLIENT = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER).build();

        final Map<String, String> cookies = new LinkedHashMap<>();
        int port;

        Browser(ConfigurableApplicationContext ctx) {
            this.port = port(ctx);
        }

        Reply send(String method, String path, String body, String... headers) {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                    .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofString(body));
            if (body != null) {
                request.header("Content-Type", "application/json");
            }
            if (!cookies.isEmpty()) {
                request.header("Cookie", cookies.entrySet().stream()
                        .map(c -> c.getKey() + "=" + c.getValue()).collect(Collectors.joining("; ")));
            }
            for (int i = 0; i < headers.length; i += 2) {
                request.header(headers[i], headers[i + 1]);
            }
            try {
                HttpResponse<String> response = CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString());
                Map<String, List<String>> responseHeaders = new HashMap<>();
                response.headers().map().forEach((k, v) ->
                        responseHeaders.put(k.toLowerCase(), new ArrayList<>(v)));
                Reply reply = new Reply(response.statusCode(), response.body(), responseHeaders);
                reply.setCookies().forEach(this::store);
                return reply;
            } catch (IOException e) {
                throw new IllegalStateException(e);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }

        private void store(String header) {
            String[] parts = header.split(";");
            String[] kv = parts[0].split("=", 2);
            boolean expired = kv.length < 2 || kv[1].isEmpty()
                    || Arrays.stream(parts).anyMatch(p -> p.trim().equalsIgnoreCase("Max-Age=0"));
            if (expired) {
                cookies.remove(kv[0]);
            } else {
                cookies.put(kv[0], kv[1]);
            }
        }

        Reply get(String path) {
            return send("GET", path, null);
        }

        /** A state-changing request carrying the CSRF token, fetching one first if there is none. */
        Reply write(String method, String path, String body) {
            if (!cookies.containsKey("XSRF-TOKEN")) {
                get("/api/auth/status");
            }
            return send(method, path, body, "X-XSRF-TOKEN", cookies.get("XSRF-TOKEN"));
        }

        /** Starts sign-in and returns the address at Google that the browser is sent to. */
        String startSignIn() {
            Reply reply = get("/api/auth/login/google");
            if (reply.status() != 302) {
                throw new AssertionError("login returned " + reply.status());
            }
            return reply.header("location");
        }

        /** The return from Google with the given identity claims. email_verified is left out when null. */
        Reply signInWith(String email, Object emailVerified) {
            Map<String, String> sent = query(startSignIn());
            String code = UUID.randomUUID().toString();
            Map<String, Object> claims = new HashMap<>();
            claims.put("sub", "sub-" + (email == null ? code : email.trim().toLowerCase()));
            claims.put("nonce", sent.get("nonce"));
            if (email != null) {
                claims.put("email", email);
            }
            if (emailVerified != null) {
                claims.put("email_verified", emailVerified);
            }
            CLAIMS.put(code, claims);
            return get("/api/auth/callback/google?code=" + code + "&state="
                    + java.net.URLEncoder.encode(sent.get("state"), StandardCharsets.UTF_8));
        }

        Browser signedIn(String email) {
            Reply reply = signInWith(email, true);
            if (reply.status() != 302 || !"/".equals(reply.redirectTarget())) {
                throw new AssertionError("sign-in failed: " + reply.status() + " " + reply.header("location"));
            }
            return this;
        }
    }

    @TestConfiguration
    static class FakeGoogle {
        @Bean
        OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> fakeTokenClient() {
            return request -> {
                String code = request.getAuthorizationExchange().getAuthorizationResponse().getCode();
                return OAuth2AccessTokenResponse.withToken("fake-google-access-token-" + code)
                        .tokenType(OAuth2AccessToken.TokenType.BEARER)
                        .scopes(Set.of("openid"))
                        .expiresIn(3600)
                        .additionalParameters(Map.of(OidcParameterNames.ID_TOKEN, code))
                        .build();
            };
        }

        @Bean
        JwtDecoderFactory<ClientRegistration> fakeIdTokenDecoderFactory() {
            return registration -> token -> {
                if (!CLAIMS.containsKey(token)) {
                    throw new JwtException("unreadable ID token");
                }
                return Jwt.withTokenValue(token)
                        .header("alg", "RS256")
                        .issuer("https://accounts.google.com")
                        .audience(List.of(registration.getClientId()))
                        .issuedAt(Instant.now())
                        .expiresAt(Instant.now().plusSeconds(3600))
                        .claims(c -> c.putAll(CLAIMS.get(token)))
                        .build();
            };
        }
    }
}
