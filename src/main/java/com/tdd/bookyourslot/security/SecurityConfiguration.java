package com.tdd.bookyourslot.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.util.StringUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.time.Duration;
import java.util.List;

import static com.tdd.bookyourslot.enumeration.RoleName.ADMIN;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;

@Configuration
@EnableWebSecurity
public class SecurityConfiguration {

    private final CustomizeAuthorizationFilter customizeAuthorizationFilter;
    private final AccessDeniedHandlerImpl accessDeniedHandler;
    private final AuthenticationEntryPointImpl authenticationEntryPoint;

    public SecurityConfiguration(CustomizeAuthorizationFilter customizeAuthorizationFilter,
                                 AccessDeniedHandlerImpl accessDeniedHandler,
                                 AuthenticationEntryPointImpl authenticationEntryPoint) {
        this.customizeAuthorizationFilter = customizeAuthorizationFilter;
        this.accessDeniedHandler = accessDeniedHandler;
        this.authenticationEntryPoint = authenticationEntryPoint;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity security) throws Exception {
        return security.csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .authorizeHttpRequests(configurer -> {
                    PublicRoutes.ROUTES.forEach(route -> configurer.requestMatchers(route.method(), route.pattern()).permitAll());

                    configurer
                            .requestMatchers(GET, "/api/v1/users/me").hasAnyAuthority("USER:READ","ADMIN:READ")
                            .requestMatchers(POST, "/api/v1/users/me/password").hasAnyAuthority("USER:WRITE","ADMIN:WRITE")
                            .requestMatchers(POST, "/api/v1/bookings").hasAnyAuthority("USER:CREATE","ADMIN:CREATE")
                            .requestMatchers(POST, "/api/v1/bookings/*/cancel").hasAnyAuthority("USER:DELETE","ADMIN:DELETE")
                            .requestMatchers(GET, "/api/v1/bookings").hasAnyAuthority("USER:READ","ADMIN:READ")
                            .requestMatchers(GET, "/api/v1/notifications").hasAnyAuthority("USER:READ","ADMIN:READ")
                            .requestMatchers(POST, "/api/v1/notifications/*/read").hasAnyAuthority("USER:WRITE","ADMIN:WRITE")
                            .requestMatchers(GET, "/api/v1/admin/**").hasAuthority("ADMIN:READ")
                            .requestMatchers(POST, "/api/v1/admin/**").hasAuthority("ADMIN:CREATE")
                            .requestMatchers("/api/v1/admin/**").hasRole(ADMIN.name())

                            .anyRequest()
                            .authenticated();
                })

                .exceptionHandling(customizer -> customizer.accessDeniedHandler(accessDeniedHandler).authenticationEntryPoint(authenticationEntryPoint))
                .sessionManagement(config -> config.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(customizeAuthorizationFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    /**
     * Which web pages a browser lets call this API from another address (e.g. the front end on localhost:4200).
     * No origin is allowed unless configured; calls from the same address, Postman or curl are never affected.
     * Tokens travel in the Authorization header, so no cookies (credentials) are allowed.
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource(@Value("${app.cors.allowed-origins:}") List<String> allowedOrigins) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(allowedOrigins.stream().filter(StringUtils::hasText).map(String::trim).toList());
        cors.setAllowedMethods(List.of("GET", "POST"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        cors.setMaxAge(Duration.ofHours(1));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        return source;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authenticationConfiguration) throws Exception {
        return authenticationConfiguration.getAuthenticationManager();
    }
}