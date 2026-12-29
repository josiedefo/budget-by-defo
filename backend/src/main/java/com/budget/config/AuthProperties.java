package com.budget.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Sign-in settings. No toString on purpose: the secret and the email list must never be logged.
 */
@ConfigurationProperties("budget.auth")
@Getter
@Setter
public class AuthProperties implements InitializingBean {

    private String googleClientId = "";
    private String googleClientSecret = "";
    private String allowedEmails = "";
    private String publicUrl = "";
    private boolean localMode = false;
    private String localBindAddress = "127.0.0.1";

    @Override
    public void afterPropertiesSet() {
        if (localMode) {
            return;
        }
        List<String> missing = new ArrayList<>();
        if (googleClientId.isBlank()) {
            missing.add("BUDGET_AUTH_GOOGLE_CLIENT_ID");
        }
        if (googleClientSecret.isBlank()) {
            missing.add("BUDGET_AUTH_GOOGLE_CLIENT_SECRET");
        }
        if (Arrays.stream(allowedEmails.split(",")).noneMatch(entry -> entry.contains("@"))) {
            missing.add("BUDGET_AUTH_ALLOWED_EMAILS");
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Sign-in is required but these settings are missing or invalid: "
                    + String.join(", ", missing)
                    + ". For a run on your own computer without sign-in, set BUDGET_AUTH_LOCAL_MODE=true.");
        }
    }

    public boolean isAllowed(String email) {
        if (email == null || email.isBlank()) {
            return false;
        }
        String wanted = normalise(email);
        return Arrays.stream(allowedEmails.split(",")).anyMatch(entry -> normalise(entry).equals(wanted));
    }

    private static String normalise(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
