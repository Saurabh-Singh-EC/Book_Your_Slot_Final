package com.tdd.bookyourslot.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AccountStatusUserDetailsChecker;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.util.StringUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.time.Duration;
import java.util.List;

import static com.tdd.bookyourslot.model.Role.ADMIN;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;

@Configuration
@EnableWebSecurity
public class SecurityConfiguration {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final JsonAccessDeniedHandler accessDeniedHandler;
    private final JsonAuthenticationEntryPoint authenticationEntryPoint;

    public SecurityConfiguration(JwtAuthenticationFilter jwtAuthenticationFilter,
                                 JsonAccessDeniedHandler accessDeniedHandler,
                                 JsonAuthenticationEntryPoint authenticationEntryPoint) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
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
                            .requestMatchers(PUT, "/api/v1/users/me").hasAnyAuthority("USER:WRITE","ADMIN:WRITE")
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
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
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
        cors.setAllowedMethods(List.of("GET", "POST", "PUT"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        cors.setMaxAge(Duration.ofHours(1));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        return source;
    }

    // Static: the filter this class needs depends, through the user service, on this encoder, so it must be
    // creatable before this configuration exists.
    @Bean
    static PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * Login with email and password. Spring checks whether the account may log in (e.g. email verified) before the
     * password by default, which would tell anyone that an email is registered but unverified: checked after it.
     */
    @Bean
    DaoAuthenticationProvider authenticationProvider(UserDetailsService userDetailsService, PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        provider.setPreAuthenticationChecks(user -> { });
        provider.setPostAuthenticationChecks(new AccountStatusUserDetailsChecker());
        return provider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authenticationConfiguration) throws Exception {
        return authenticationConfiguration.getAuthenticationManager();
    }
}
