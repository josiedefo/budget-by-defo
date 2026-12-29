package com.budget.controller;

import com.budget.config.AuthProperties;
import com.budget.dto.AuthStatusDTO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthProperties auth;
    private final CookieSerializer cookieSerializer;

    @GetMapping("/status")
    public ResponseEntity<AuthStatusDTO> status(@AuthenticationPrincipal OidcUser user,
                                                HttpServletRequest request, HttpServletResponse response) {
        if (auth.isLocalMode()) {
            return ResponseEntity.ok(new AuthStatusDTO(false, true));
        }
        HttpSession session = user == null ? null : request.getSession(false);
        if (session != null) {
            // Spring Session sets the cookie only when the session is created. Setting it again restarts
            // its Max-Age, so someone who uses the app daily is not signed out when the first one ends.
            cookieSerializer.writeCookieValue(
                    new CookieSerializer.CookieValue(request, response, session.getId()));
        }
        return ResponseEntity.ok(new AuthStatusDTO(true, user != null));
    }
}
