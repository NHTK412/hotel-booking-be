package com.example.hotelbooking.config;

import java.util.Arrays;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;

import com.example.hotelbooking.security.handler.CustomAccessDeniedHandler;
import com.example.hotelbooking.security.handler.CustomAuthenticationEntryPoint;
import com.example.hotelbooking.security.jwt.JwtAuthFilter;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

        @Bean
        public PasswordEncoder passwordEncoder() {
                return new BCryptPasswordEncoder();
        }

        @Value("${cors.allowed-origins:http://localhost:5173,http://localhost:3000}")
        private String allowedOriginsProp;

        private final CustomAuthenticationEntryPoint authenticationEntryPoint;
        private final CustomAccessDeniedHandler accessDeniedHandler;
        private final JwtAuthFilter jwtAuthFilter;

        public SecurityConfig(
                        CustomAuthenticationEntryPoint authenticationEntryPoint,
                        CustomAccessDeniedHandler accessDeniedHandler,
                        JwtAuthFilter jwtAuthFilter) {
                this.authenticationEntryPoint = authenticationEntryPoint;
                this.accessDeniedHandler = accessDeniedHandler;
                this.jwtAuthFilter = jwtAuthFilter;
        }

        @Bean
        public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {

                List<String> allowedOrigins = Arrays.stream(allowedOriginsProp.split(","))
                                .map(String::trim)
                                .filter(s -> !s.isEmpty())
                                .toList();

                http.cors(cors -> cors.configurationSource(request -> {
                        CorsConfiguration corsConfiguration = new CorsConfiguration();
                        corsConfiguration.setAllowedOrigins(allowedOrigins);
                        corsConfiguration.setAllowedMethods(List.of(
                                        "GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"));
                        corsConfiguration.setAllowedHeaders(List.of(
                                        "Authorization",
                                        "Content-Type",
                                        "Accept",
                                        "Cache-Control",
                                        "X-Requested-With",
                                        "X-Client-Version",
                                        "X-Client-Platform",
                                        "X-Device-Id",
                                        "X-Trace-Id",
                                        "X-Refresh-Token"));
                        corsConfiguration.setExposedHeaders(List.of("Authorization", "X-Trace-Id", "Retry-After"));
                        corsConfiguration.setAllowCredentials(true);
                        return corsConfiguration;
                }));

                http.csrf(csrf -> csrf.disable());

                http.sessionManagement(
                                session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));

                http.authorizeHttpRequests(auth -> auth
                                .requestMatchers("/auth/logout-all").authenticated()
                                .requestMatchers(
                                                "/auth/**",
                                                "/actuator/health",
                                                "/actuator/health/**",
                                                "/swagger-ui/**",
                                                "/swagger-ui.html",
                                                "/v3/api-docs/**",
                                                "/images/**")
                                .permitAll()
                                .requestMatchers("/actuator/**").hasRole("ADMIN")
                                .requestMatchers(org.springframework.http.HttpMethod.POST,
                                                "/zalopay/callback",
                                                "/payments/zalopay/callback")
                                .permitAll()
                                .requestMatchers(org.springframework.http.HttpMethod.GET,
                                                "/payments/vnpay/ipn",
                                                "/payments/vnpay/return",
                                                "/feedbacks/walk-in/verify")
                                .permitAll()
                                .requestMatchers(org.springframework.http.HttpMethod.POST,
                                                "/feedbacks/walk-in")
                                .permitAll()
                                .requestMatchers(
                                                "/accommodations/my",
                                                "/accommodations/favorite",
                                                "/accommodations/favorite/**",
                                                "/room-types/host")
                                .authenticated()
                                .requestMatchers(org.springframework.http.HttpMethod.GET,
                                                "/locations/**",
                                                "/accommodations",
                                                "/accommodations/search",
                                                "/accommodations/nearby",
                                                "/accommodations/{accommodationId}",
                                                "/room-types/search",
                                                "/room-types/accommodations/{accommodationId}",
                                                "/room-types/{roomTypeId}",
                                                "/room-types/{roomTypeId}/rooms",
                                                "/reviews",
                                                "/vouchers")
                                .permitAll()
                                .anyRequest().authenticated());

                http.exceptionHandling(ex -> ex
                                .authenticationEntryPoint(authenticationEntryPoint)
                                .accessDeniedHandler(accessDeniedHandler));

                http.addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);

                return http.build();
        }
}
