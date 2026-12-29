package com.budget.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.server.servlet.ConfigurableServletWebServerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizationRequestRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.savedrequest.NullRequestCache;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;

import static org.springframework.security.config.Customizer.withDefaults;

@Slf4j
@Configuration
@EnableConfigurationProperties(AuthProperties.class)
public class SecurityConfig {

    private static final String EMAIL_NOT_ALLOWED = "email_not_allowed";
    private static final Duration UNFINISHED_SIGN_IN_TIMEOUT = Duration.ofMinutes(10);

    /** One chain that branches on local mode, so no property value can leave the app without one. */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, AuthProperties auth,
                                                   @Value("${spring.session.timeout}") Duration sessionTimeout)
            throws Exception {
        if (auth.isLocalMode()) {
            return http
                    .authorizeHttpRequests(a -> a.anyRequest().permitAll())
                    .csrf(c -> c.disable())
                    .logout(l -> l.disable())
                    .requestCache(c -> c.requestCache(new NullRequestCache()))
                    .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                    .addFilterBefore(new LocalHostOnlyFilter(), SecurityContextHolderFilter.class)
                    .build();
        }

        ClientRegistrationRepository clients = new InMemoryClientRegistrationRepository(googleClient(auth));

        return http
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/api/auth/**").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers("/actuator/**").denyAll()
                        // The app's screens and static files, which hold no budget data.
                        .anyRequest().permitAll())
                .cors(withDefaults())
                .csrf(c -> c.spa())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((request, response, ex) -> writeSignInRequired(response))
                        .accessDeniedHandler((request, response, ex) -> {
                            if (isSignedIn()) {
                                writeError(response, HttpServletResponse.SC_FORBIDDEN,
                                        "Request refused. Please sign in again.");
                            } else {
                                writeSignInRequired(response);
                            }
                        }))
                .requestCache(c -> c.requestCache(new NullRequestCache()))
                .oauth2Login(o -> o
                        // Stops Spring generating its own sign-in page.
                        .loginPage("/")
                        .clientRegistrationRepository(clients)
                        .authorizationEndpoint(a -> a
                                .authorizationRequestResolver(accountChooserResolver(clients))
                                .authorizationRequestRepository(shortLivedRequestRepository()))
                        .redirectionEndpoint(r -> r.baseUri("/api/auth/callback/*"))
                        .userInfoEndpoint(u -> u.oidcUserService(allowedUserService(auth)))
                        .successHandler(successHandler(sessionTimeout))
                        .failureHandler(failureHandler()))
                .logout(l -> l
                        .logoutUrl("/api/auth/logout")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
                // Early, so a removed person is signed out before CSRF or sign-in handling sees them.
                .addFilterAfter(new AllowedEmailFilter(auth), SecurityContextHolderFilter.class)
                .build();
    }

    /** Ordered after Boot's own customizer, so that {@code server.address} does not override it. */
    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE)
    public WebServerFactoryCustomizer<ConfigurableServletWebServerFactory> localBindAddressCustomizer(
            AuthProperties auth) {
        return factory -> {
            if (auth.isLocalMode()) {
                try {
                    factory.setAddress(InetAddress.getByName(auth.getLocalBindAddress()));
                } catch (UnknownHostException e) {
                    throw new IllegalStateException("BUDGET_AUTH_LOCAL_BIND_ADDRESS is not a usable address", e);
                }
            }
        };
    }

    private static ClientRegistration googleClient(AuthProperties auth) {
        String redirectUri = auth.getPublicUrl().isBlank()
                ? "{baseUrl}/api/auth/callback/{registrationId}"
                : auth.getPublicUrl().trim().replaceAll("/+$", "") + "/api/auth/callback/google";
        return CommonOAuth2Provider.GOOGLE.getBuilder("google")
                .clientId(auth.getGoogleClientId())
                .clientSecret(auth.getGoogleClientSecret())
                .scope("openid", "email")
                .redirectUri(redirectUri)
                .build();
    }

    private static DefaultOAuth2AuthorizationRequestResolver accountChooserResolver(
            ClientRegistrationRepository clients) {
        DefaultOAuth2AuthorizationRequestResolver resolver =
                new DefaultOAuth2AuthorizationRequestResolver(clients, "/api/auth/login");
        resolver.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce()
                .andThen(builder -> builder.additionalParameters(p -> p.put("prompt", "select_account"))));
        return resolver;
    }

    /** Saving the request creates a session; abandoned attempts must not keep it for 30 days. */
    private static AuthorizationRequestRepository<OAuth2AuthorizationRequest> shortLivedRequestRepository() {
        HttpSessionOAuth2AuthorizationRequestRepository delegate =
                new HttpSessionOAuth2AuthorizationRequestRepository();
        return new AuthorizationRequestRepository<>() {
            @Override
            public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
                return delegate.loadAuthorizationRequest(request);
            }

            @Override
            public void saveAuthorizationRequest(OAuth2AuthorizationRequest authorizationRequest,
                                                 HttpServletRequest request, HttpServletResponse response) {
                delegate.saveAuthorizationRequest(authorizationRequest, request, response);
                HttpSession session = request.getSession(false);
                if (authorizationRequest != null && session != null && !isSignedIn()) {
                    session.setMaxInactiveInterval((int) UNFINISHED_SIGN_IN_TIMEOUT.toSeconds());
                }
            }

            @Override
            public OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request,
                                                                         HttpServletResponse response) {
                return delegate.removeAuthorizationRequest(request, response);
            }
        };
    }

    private static OAuth2UserService<OidcUserRequest, OidcUser> allowedUserService(AuthProperties auth) {
        OidcUserService delegate = new OidcUserService();
        return request -> {
            OidcUser user = delegate.loadUser(request);
            if (!Boolean.TRUE.equals(user.getEmailVerified()) || !auth.isAllowed(user.getEmail())) {
                throw new OAuth2AuthenticationException(new OAuth2Error(EMAIL_NOT_ALLOWED));
            }
            return user;
        };
    }

    private static AuthenticationSuccessHandler successHandler(Duration sessionTimeout) {
        return (request, response, authentication) -> {
            // Undoes the short limit set while the sign-in was unfinished.
            request.getSession().setMaxInactiveInterval((int) sessionTimeout.toSeconds());
            response.sendRedirect(request.getContextPath() + "/");
        };
    }

    private static AuthenticationFailureHandler failureHandler() {
        return (request, response, exception) -> {
            String code = exception instanceof OAuth2AuthenticationException oauth
                    ? oauth.getError().getErrorCode()
                    : exception.getClass().getSimpleName();
            log.warn("Sign-in failed: {}", code);
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.invalidate();
            }
            SecurityContextHolder.clearContext();
            String reason = EMAIL_NOT_ALLOWED.equals(code) ? "denied" : "failed";
            response.sendRedirect(request.getContextPath() + "/?signin=" + reason);
        };
    }

    private static boolean isSignedIn() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
    }

    private static void writeSignInRequired(HttpServletResponse response) throws IOException {
        writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "Please sign in.");
    }

    /** Messages are fixed strings, so they need no escaping. */
    private static void writeError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"message\":\"" + message + "\"}");
    }
}
