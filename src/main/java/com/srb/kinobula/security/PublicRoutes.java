package com.srb.kinobula.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpMethod;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.PathMatcher;

import java.util.List;

/**
 * Routes that need no token. Used by both {@link SecurityConfiguration} (permitAll) and the JWT filter
 * (skips token checks), so the two lists cannot drift apart.
 *
 * <p>Browsing routes are public for GET only: a future admin POST/PUT on the same path stays protected.
 * Use {@code *} (one path segment) rather than {@code **}, so new sub-paths are not public by accident.
 */
public final class PublicRoutes {

    public record Route(HttpMethod method, String pattern) {

        boolean matches(String requestMethod, String path) {
            return (method == null || method.matches(requestMethod)) && PATH_MATCHER.match(pattern, path);
        }
    }

    private static final PathMatcher PATH_MATCHER = new AntPathMatcher();

    public static final List<Route> ROUTES = List.of(
            new Route(null, "/api/v1/auth/register"),
            new Route(HttpMethod.POST, "/api/v1/auth/email-verification/confirm"),
            new Route(HttpMethod.POST, "/api/v1/auth/email-verification/resend"),
            new Route(null, "/api/v1/auth/login"),
            new Route(HttpMethod.POST, "/api/v1/auth/refresh-token"),
            new Route(null, "/api/v1/auth/password-reset"),
            new Route(HttpMethod.GET, "/api/v1/auth/password-reset/*"),
            new Route(null, "/api/v1/auth/password-reset/confirm"),
            new Route(null, "/error"),
            new Route(HttpMethod.GET, "/actuator/health"),
            new Route(HttpMethod.GET, "/actuator/health/*"),
            new Route(HttpMethod.GET, "/api/v1/movies"),
            new Route(HttpMethod.GET, "/api/v1/movies/*"),
            new Route(HttpMethod.GET, "/api/v1/showtimes"),
            new Route(HttpMethod.GET, "/api/v1/showtimes/*/seats"),
            // The API documentation; where it is turned off (prod), these answer 404.
            new Route(HttpMethod.GET, "/v3/api-docs"),
            new Route(HttpMethod.GET, "/v3/api-docs/*"),
            new Route(HttpMethod.GET, "/swagger-ui.html"),
            new Route(HttpMethod.GET, "/swagger-ui/*")
    );

    private PublicRoutes() {
    }

    public static boolean matches(HttpServletRequest request) {
        return matches(request.getMethod(), request.getRequestURI());
    }

    /** Also takes a documented path such as {@code /api/v1/movies/{movieId}}: {@code *} matches the placeholder. */
    public static boolean matches(String method, String path) {
        return ROUTES.stream().anyMatch(route -> route.matches(method, path));
    }
}
