package com.tdd.bookyourslot.security;

import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;
import org.springframework.security.authentication.CredentialsExpiredException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

import static org.springframework.http.HttpHeaders.AUTHORIZATION;

/**
 * Authenticates every non-public request from its "Authorization: Bearer &lt;access token&gt;" header.
 * A missing, invalid or expired token, or one issued before the user's last password change, gets 401 here;
 * permissions are then checked by {@code SecurityConfiguration}.
 */
@Component
@Slf4j
public class CustomizeAuthorizationFilter extends OncePerRequestFilter {

    private static final String TOKEN_PREFIX = "Bearer ";
    private static final String MISSING_TOKEN_MESSAGE = "Invalid or missing authorization token";

    private final TokenProvider tokenProvider;
    private final ErrorResponseWriter errorResponseWriter;

    public CustomizeAuthorizationFilter(TokenProvider tokenProvider, ErrorResponseWriter errorResponseWriter) {
        this.tokenProvider = tokenProvider;
        this.errorResponseWriter = errorResponseWriter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return PublicRoutes.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        try {
            authenticate(request);
        } catch (JWTVerificationException | IllegalArgumentException | AuthenticationException e) {
            // Missing, malformed, forged or expired token, a token for a user that no longer exists,
            // or one issued before the password changed.
            SecurityContextHolder.clearContext();
            log.debug("Rejected request to {}: {}", request.getRequestURI(), e.getMessage());
            errorResponseWriter.writeUnauthorized(response, clientMessage(e));
            return;
        } catch (Exception e) {
            // Unexpected failure while authenticating (e.g. database unavailable): not the client's fault.
            errorResponseWriter.processError(response, e);
            return;
        }

        try {
            filterChain.doFilter(request, response);
        } catch (Exception e) {
            errorResponseWriter.processError(response, e);
        }
    }

    /** Our own messages say what to do; any other reason (the JWT library's wording) stays in the log. */
    private static String clientMessage(Exception exception) {
        return exception instanceof IllegalArgumentException || exception instanceof CredentialsExpiredException
                ? exception.getMessage()
                : TokenProvider.INVALID_TOKEN_MESSAGE;
    }

    private void authenticate(HttpServletRequest request) {
        String header = request.getHeader(AUTHORIZATION);
        if (header == null || !header.startsWith(TOKEN_PREFIX)) {
            throw new IllegalArgumentException(MISSING_TOKEN_MESSAGE);
        }
        DecodedJWT token = tokenProvider.verify(header.substring(TOKEN_PREFIX.length()));
        String email = token.getSubject();
        if (!StringUtils.hasLength(email)) {
            SecurityContextHolder.clearContext();
            return;
        }
        SecurityContextHolder.getContext().setAuthentication(tokenProvider.getAuthentication(token, request));
    }
}
