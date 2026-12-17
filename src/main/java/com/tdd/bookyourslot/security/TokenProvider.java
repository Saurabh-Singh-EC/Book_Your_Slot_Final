package com.tdd.bookyourslot.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.exceptions.InvalidClaimException;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.tdd.bookyourslot.exception.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.util.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.CredentialsExpiredException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Date;
import java.util.List;

import static com.auth0.jwt.algorithms.Algorithm.HMAC512;
import static java.lang.System.currentTimeMillis;

@Component
public class TokenProvider {

    private static final String AUTHORITIES = "authorities";
    private static final String TOKEN_VERSION = "ver";
    // Marks refresh tokens, so an access token cannot be exchanged for new access tokens.
    private static final String TOKEN_USE = "token_use";
    private static final String REFRESH_USE = "refresh";
    public static final String ISSUER = "bookyourslot";
    /** Who the token is for: this API. A token made for another service is refused here. */
    public static final String AUDIENCE = "bookyourslot-api";
    private static final long ACCESS_TOKEN_EXPIRATION_TIME = 1_800_000;    // 30 minutes
    private static final long REFRESH_TOKEN_EXPIRATION_TIME = 432_000_000; // 5 days
    // HS512 needs a key of at least 512 bits (RFC 7518 §3.2).
    private static final int MIN_SECRET_BYTES = 64;
    static final String PASSWORD_CHANGED_MESSAGE = "Your password was changed. Please log in again.";
    static final String INVALID_REFRESH_TOKEN_MESSAGE = "Your session has expired or is not valid. Please log in again.";

    private final String secret;
    private final UserDetailsServiceImpl userDetailsService;

    public TokenProvider(UserDetailsServiceImpl userDetailsService, @Value("${jwt.secret}") String secret) {
        validateSecret(secret);
        this.secret = secret;
        this.userDetailsService = userDetailsService;
    }

    private static void validateSecret(String secret) {
        if (!StringUtils.hasText(secret)) {
            throw new IllegalStateException("jwt.secret is not set. Provide it through the JWT_SECRET environment variable.");
        }
        if (secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("jwt.secret must be at least " + MIN_SECRET_BYTES + " bytes long for HS512.");
        }
    }

    public String createAccessToken(UserDetailsImpl user) {
        String[] authorities = user.getAuthorities().stream().map(GrantedAuthority::getAuthority).toArray(String[]::new);
        return JWT.create()
                .withIssuer(ISSUER)
                .withAudience(AUDIENCE)
                .withIssuedAt(new Date())
                .withSubject(user.getUsername())
                .withClaim(TOKEN_VERSION, user.getUserInfo().getTokenVersion())
                .withArrayClaim(AUTHORITIES, authorities)
                .withExpiresAt(new Date(currentTimeMillis() + ACCESS_TOKEN_EXPIRATION_TIME))
                .sign(HMAC512(secret));
    }

    public String createRefreshToken(UserDetailsImpl user) {
        return JWT.create()
                .withIssuer(ISSUER)
                .withAudience(AUDIENCE)
                .withIssuedAt(new Date())
                .withSubject(user.getUsername())
                .withClaim(TOKEN_VERSION, user.getUserInfo().getTokenVersion())
                .withClaim(TOKEN_USE, REFRESH_USE)
                .withExpiresAt(new Date(currentTimeMillis() + REFRESH_TOKEN_EXPIRATION_TIME))
                .sign(HMAC512(secret));
    }

    public DecodedJWT verify(String token) {
        return JWT.require(HMAC512(secret)).withIssuer(ISSUER).withAudience(AUDIENCE).build().verify(token);
    }

    public List<GrantedAuthority> getGrantedAuthorities(DecodedJWT token) {
        String[] authorities = token.getClaim(AUTHORITIES).asArray(String.class);
        if (authorities == null) {
            throw new InvalidClaimException("The token has no authorities. Use an access token.");
        }
        return Arrays.stream(authorities).<GrantedAuthority>map(SimpleGrantedAuthority::new).toList();
    }

    public Authentication getAuthentication(DecodedJWT token, HttpServletRequest request) {
        List<GrantedAuthority> authorities = getGrantedAuthorities(token);
        UserDetailsImpl user = currentUser(token);
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(user, null, authorities);
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        return authentication;
    }

    /** Loads the user fresh, so the new access token carries their current role. */
    public UserDetailsImpl verifyRefreshToken(String refreshToken) {
        try {
            DecodedJWT token = verify(refreshToken);
            if (!REFRESH_USE.equals(token.getClaim(TOKEN_USE).asString())) {
                throw new InvalidClaimException("Not a refresh token.");
            }
            return currentUser(token);
        } catch (JWTVerificationException | UsernameNotFoundException e) {
            throw ApiException.unauthorized(INVALID_REFRESH_TOKEN_MESSAGE);
        } catch (CredentialsExpiredException e) {
            throw ApiException.unauthorized(PASSWORD_CHANGED_MESSAGE);
        }
    }

    private UserDetailsImpl currentUser(DecodedJWT token) {
        UserDetailsImpl user = (UserDetailsImpl) userDetailsService.loadUserByUsername(token.getSubject());
        if (tokenVersionOf(token) != user.getUserInfo().getTokenVersion()) {
            throw new CredentialsExpiredException(PASSWORD_CHANGED_MESSAGE);
        }
        return user;
    }

    /** Tokens issued before token versions existed carry none: they count as version 0. */
    private static int tokenVersionOf(DecodedJWT token) {
        Integer version = token.getClaim(TOKEN_VERSION).asInt();
        return version == null ? 0 : version;
    }
}
