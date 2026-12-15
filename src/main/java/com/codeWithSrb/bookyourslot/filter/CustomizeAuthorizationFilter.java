package com.codeWithSrb.bookyourslot.filter;

import com.auth0.jwt.exceptions.JWTVerificationException;
import com.codeWithSrb.bookyourslot.config.PublicRoutes;
import com.codeWithSrb.bookyourslot.provider.TokenProvider;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.codeWithSrb.bookyourslot.util.ExceptionUtils.processError;
import static com.codeWithSrb.bookyourslot.util.ExceptionUtils.writeUnauthorized;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;

@Component
@Slf4j
public class CustomizeAuthorizationFilter extends OncePerRequestFilter {

    private static final String TOKEN_PREFIX = "Bearer ";
    private static final String EMAIL_KEY = "email";
    private static final String TOKEN_KEY = "token";
    private static final String MISSING_TOKE_EXCEPTION = "Invalid or missing authorization token";

    private final TokenProvider tokenProvider;

    public CustomizeAuthorizationFilter(TokenProvider tokenProvider) {
        this.tokenProvider = tokenProvider;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {

        try {
            authenticate(request);
        } catch (JWTVerificationException | IllegalArgumentException | AuthenticationException e) {
            // Missing, malformed, forged or expired token, or a token for a user that no longer exists.
            SecurityContextHolder.clearContext();
            log.debug("Rejected request to {}: {}", request.getRequestURI(), e.getMessage());
            writeUnauthorized(response, e.getMessage());
            return;
        } catch (Exception e) {
            // Unexpected failure while authenticating (e.g. database unavailable): not the client's fault.
            processError(request, response, e);
            return;
        }

        try {
            filterChain.doFilter(request, response);
        } catch (Exception e) {
            processError(request, response, e);
        }
    }

    private void authenticate(HttpServletRequest request) {
        Map<String, String> values = getRequestValues(request);
        String token = values.get(TOKEN_KEY);
        String email = values.get(EMAIL_KEY);

        if (isValidRequest(values, request)) {
            List<GrantedAuthority> grantedAuthorities = tokenProvider.getGrantedAuthorities(token);
            Authentication authentication = tokenProvider.getAuthentication(email, grantedAuthorities, request);
            SecurityContextHolder.getContext().setAuthentication(authentication);
        } else {
            SecurityContextHolder.clearContext();
        }
    }

    private boolean isValidRequest(Map<String, String> values, HttpServletRequest request) {
        return tokenProvider.isSubjectAndTokenValid(values.get(EMAIL_KEY), values.get(TOKEN_KEY), request);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return PublicRoutes.matches(request);
    }

    private Map<String, String> getRequestValues(HttpServletRequest request) {
        String token = extractToken(request).orElseThrow(() -> new IllegalArgumentException(MISSING_TOKE_EXCEPTION));
        return Map.of(EMAIL_KEY, tokenProvider.getSubject(token, request), TOKEN_KEY, token);
    }

    private Optional<String> extractToken(HttpServletRequest request) {
        return Optional.ofNullable(request.getHeader(AUTHORIZATION))
                .filter(header -> header.startsWith(TOKEN_PREFIX))
                .map(header -> header.substring(TOKEN_PREFIX.length()));
    }
}