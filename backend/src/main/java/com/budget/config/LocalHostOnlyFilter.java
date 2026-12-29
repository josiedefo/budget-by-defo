package com.budget.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.regex.Pattern;

/**
 * Local mode has no sign-in, so it answers only to local host names. Both the server name and the raw
 * Host header are checked, because a forwarded header can change the former.
 * Not a bean: Spring Boot would also register it outside the security chain.
 */
class LocalHostOnlyFilter extends OncePerRequestFilter {

    private static final Pattern LOCAL_NAME =
            Pattern.compile("localhost|127\\.0\\.0\\.1|\\[::1]", Pattern.CASE_INSENSITIVE);
    private static final Pattern LOCAL_HOST_HEADER =
            Pattern.compile("(" + LOCAL_NAME.pattern() + ")(:\\d*)?", Pattern.CASE_INSENSITIVE);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String host = request.getHeader("Host");
        if (!LOCAL_NAME.matcher(request.getServerName()).matches()
                || (host != null && !LOCAL_HOST_HEADER.matcher(host).matches())) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        chain.doFilter(request, response);
    }
}
