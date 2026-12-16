package com.paypulse.backend.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.paypulse.backend.common.error.ErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.actuate.autoconfigure.security.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.io.IOException;
import java.util.Map;

/**
 * Stateless JWT security for the staff (admin/agent) API surface.
 *
 * <p>Devices and payment gateways are <em>not</em> authenticated with JWT:
 * <ul>
 *   <li>Device traffic is authenticated by a per-request ECDSA signature over the
 *       device's hardware-backed key — see {@link DeviceSignatureFilter}.</li>
 *   <li>Paynow webhooks are authenticated by the gateway's SHA-512 hash, checked
 *       inside the payment service, never by a bearer token.</li>
 * </ul>
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final DeviceSignatureFilter deviceSignatureFilter;
    private final UserDetailsService userDetailsService;
    private final ObjectMapper objectMapper;

    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter,
                          DeviceSignatureFilter deviceSignatureFilter,
                          AppUserDetailsService userDetailsService,
                          ObjectMapper objectMapper) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
        this.deviceSignatureFilter = deviceSignatureFilter;
        this.userDetailsService = userDetailsService;
        this.objectMapper = objectMapper;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return provider::authenticate;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> {
                })
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth
                        // --- public infra / docs ---
                        .requestMatchers(EndpointRequest.to("health", "info", "prometheus")).permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        // --- auth ---
                        .requestMatchers("/api/v1/auth/login", "/api/v1/auth/refresh").permitAll()
                        .requestMatchers("/api/v1/customer/auth/login").permitAll()
                        .requestMatchers("/api/v1/client/auth", "/api/v1/client/login").permitAll()
                        .requestMatchers("/api/v1/customer/**").hasRole("CUSTOMER")
                        .requestMatchers("/api/v1/client/**").hasAnyRole("CLIENT", "CUSTOMER")
                        // --- public server signing keys (public keys are not secret; the DPC
                        //     and tools pin/refresh them from here) ---
                        .requestMatchers("/api/v1/public/**").permitAll()
                        // --- device enrollment: redeem is public (bootstrap, token-gated);
                        //     issuing a token requires an authenticated staff member ---
                        .requestMatchers("/api/v1/enrollment/redeem").permitAll()
                        .requestMatchers("/api/v1/enrollment/**").authenticated()
                        .requestMatchers("/api/v1/device/**").hasRole("DEVICE")
                        // --- payment gateway webhooks (gateway hash verified in service) ---
                        .requestMatchers("/api/v1/payments/webhook/**").permitAll()
                        .requestMatchers("/api/v1/payments/**").hasAnyRole("CUSTOMER", "ADMIN", "FIELD_AGENT")
                        // --- role-scoped admin APIs ---
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/v1/agent/**").hasAnyRole("ADMIN", "FIELD_AGENT")
                        .requestMatchers("/api/v1/reports/**").hasAnyRole("ADMIN", "FINANCE_OFFICER")
                        .anyRequest().authenticated())
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((req, res, e) ->
                                writeProblem(res, HttpServletResponse.SC_UNAUTHORIZED, ErrorCode.UNAUTHORIZED,
                                        "Authentication required"))
                        .accessDeniedHandler((req, res, e) ->
                                writeProblem(res, HttpServletResponse.SC_FORBIDDEN, ErrorCode.FORBIDDEN,
                                        "Access denied")))
                // Device filter runs first: it only acts on device-signed requests.
                .addFilterBefore(deviceSignatureFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    private void writeProblem(HttpServletResponse res, int status, ErrorCode code, String detail) throws IOException {
        res.setStatus(status);
        res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(res.getOutputStream(), Map.of(
                "type", "about:blank",
                "title", code.defaultTitle(),
                "status", status,
                "detail", detail,
                "code", code.name()));
    }
}
