package com.aquasmart.common.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

/**
 * Shared HTTP configuration for every AquaSmart Spring Boot service.
 *
 * <ul>
 *   <li>JSON: ISO-8601 timestamps (never epoch millis) and stable field order;</li>
 *   <li>security: stateless REST services. Health, OpenAPI and Swagger UI are
 *       public; every {@code /api/**} endpoint requires HTTP Basic credentials
 *       configured through environment variables (see {@link ApiSecurityProperties}).</li>
 * </ul>
 */
@Configuration
@EnableMethodSecurity
public class SharedWebConfig {

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer aquasmartJackson() {
        return builder -> builder
                .modules(new JavaTimeModule())
                .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .featuresToDisable(SerializationFeature.FAIL_ON_EMPTY_BEANS);
    }

    /**
     * Local accounts from environment variables. Declared here (same class as
     * the filter chain) so it is always part of the component-scanned slice.
     */
    @Bean({"aquasmartUsers", "userDetailsService"})

    public UserDetailsService aquasmartUsers(
            PasswordEncoder encoder,
            @Value("${aquasmart.security.user:viewer}") String viewerUser,
            @Value("${aquasmart.security.password:}") String viewerPassword,
            @Value("${aquasmart.security.admin-user:operator}") String adminUser,
            @Value("${aquasmart.security.admin-password:}") String adminPassword) {
        InMemoryUserDetailsManager manager = new InMemoryUserDetailsManager();
        manager.createUser(User.withUsername(viewerUser)
                .password(BlankPassword.isBlank(viewerPassword) ? BlankPassword.DISABLED : encoder.encode(viewerPassword))
                .roles("VIEWER")
                .build());
        if (!BlankPassword.isBlank(adminPassword)) {
            manager.createUser(User.withUsername(adminUser)
                    .password(encoder.encode(adminPassword))
                    .roles("VIEWER", "OPERATOR")
                    .build());
        }
        return manager;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain aquasmartSecurityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(Customizer.withDefaults())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().permitAll());
        return http.build();
    }
}
