package com.codeWithSrb.bookyourslot.config;

import com.codeWithSrb.bookyourslot.filter.CustomizeAuthorizationFilter;
import com.codeWithSrb.bookyourslot.service.UserDetailsServiceImpl;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import static com.codeWithSrb.bookyourslot.enumeration.RoleName.ADMIN;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;

@Configuration
@EnableWebSecurity
public class SecurityConfiguration {

    private final CustomizeAuthorizationFilter customizeAuthorizationFilter;
    private final PasswordEncoder passwordEncoder;
    private final AccessDeniedHandlerImpl accessDeniedHandler;
    private final AuthenticationEntryPointImpl authenticationEntryPoint;
    private final UserDetailsServiceImpl userDetailsService;

    public SecurityConfiguration(CustomizeAuthorizationFilter customizeAuthorizationFilter,
                                 PasswordEncoder passwordEncoder,
                                 AccessDeniedHandlerImpl accessDeniedHandler,
                                 AuthenticationEntryPointImpl authenticationEntryPoint,
                                 UserDetailsServiceImpl userDetailsService) {
        this.customizeAuthorizationFilter = customizeAuthorizationFilter;
        this.passwordEncoder = passwordEncoder;
        this.accessDeniedHandler = accessDeniedHandler;
        this.authenticationEntryPoint = authenticationEntryPoint;
        this.userDetailsService = userDetailsService;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity security) throws Exception {
        return security.csrf(AbstractHttpConfigurer::disable)
                .cors(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(configurer -> {
                    PublicRoutes.ROUTES.forEach(route -> configurer.requestMatchers(route.method(), route.pattern()).permitAll());

                    configurer
                            .requestMatchers(GET, "/api/v1/booking/user/profile").hasAnyAuthority("USER:READ","ADMIN:READ")
                            .requestMatchers(POST, "/api/v1/booking/user/reset-password").hasAnyAuthority("USER:WRITE","ADMIN:WRITE")
                            .requestMatchers(POST, "/api/v1/booking/book").hasAnyAuthority("USER:CREATE","ADMIN:CREATE")
                            .requestMatchers(POST, "/api/v1/booking/cancel").hasAnyAuthority("USER:DELETE","ADMIN:DELETE")
                            .requestMatchers(GET, "/api/v1/booking").hasAnyAuthority("USER:READ","ADMIN:READ")
                            .requestMatchers(GET, "/api/v1/notifications").hasAnyAuthority("USER:READ","ADMIN:READ")
                            .requestMatchers(POST, "/api/v1/notifications/*/read").hasAnyAuthority("USER:WRITE","ADMIN:WRITE")
                            // Catalogue management: admins only, whatever the method.
                            .requestMatchers(GET, "/api/v1/admin/**").hasAuthority("ADMIN:READ")
                            .requestMatchers(POST, "/api/v1/admin/**").hasAuthority("ADMIN:CREATE")
                            .requestMatchers("/api/v1/admin/**").hasRole(ADMIN.name())

                            .anyRequest()
                            .authenticated();
                })

                .exceptionHandling(customizer -> customizer.accessDeniedHandler(accessDeniedHandler).authenticationEntryPoint(authenticationEntryPoint))
                .sessionManagement(config -> config.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(customizeAuthorizationFilter, UsernamePasswordAuthenticationFilter.class)
                .authenticationProvider(authenticationProvider())
                .build();
    }

    @Bean
    public AuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider daoAuthenticationProvider = new DaoAuthenticationProvider();
        daoAuthenticationProvider.setUserDetailsService(userDetailsService);
        daoAuthenticationProvider.setPasswordEncoder(passwordEncoder);
        return daoAuthenticationProvider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authenticationConfiguration) throws Exception {
        return authenticationConfiguration.getAuthenticationManager();
    }
}