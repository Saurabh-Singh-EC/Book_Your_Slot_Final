package com.tdd.bookyourslot.security;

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

    /** A public route. A null method means any method. */
    public record Route(HttpMethod method, String pattern) {

        boolean matches(HttpServletRequest request) {
            return (method == null || method.matches(request.getMethod()))
                    && PATH_MATCHER.match(pattern, request.getRequestURI());
        }
    }

    private static final PathMatcher PATH_MATCHER = new AntPathMatcher();

    public static final List<Route> ROUTES = List.of(
            // Account
            new Route(null, "/api/v1/booking/register"),
            new Route(null, "/api/v1/booking/login"),
            new Route(HttpMethod.POST, "/api/v1/booking/refresh-token"),
            new Route(null, "/api/v1/booking/reset-password"),
            new Route(null, "/api/v1/booking/verify/password/**"),
            new Route(null, "/api/v1/booking/reset-password/key"),
            new Route(null, "/error"),
            // Health checks (Kubernetes probes); they answer only UP or DOWN.
            new Route(HttpMethod.GET, "/actuator/health"),
            new Route(HttpMethod.GET, "/actuator/health/*"),
            // Browsing
            new Route(HttpMethod.GET, "/api/v1/movies"),
            new Route(HttpMethod.GET, "/api/v1/movies/*"),
            new Route(HttpMethod.GET, "/api/v1/showtimes/*/seats")
    );

    private PublicRoutes() {
    }

    public static boolean matches(HttpServletRequest request) {
        return ROUTES.stream().anyMatch(route -> route.matches(request));
    }
}
