package com.paypulse.backend.common.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * CORS and Chrome Private Network Access configuration for the admin web console.
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final List<String> allowedOriginPatterns;

    public WebConfig(@Value("${paypulse.security.allowed-origins:http://localhost:3000}") String allowedOrigins,
                     @Value("${paypulse.base-url:}") String baseUrl) {
        List<String> patterns = new ArrayList<>();
        Arrays.stream(allowedOrigins.split("\\s*,\\s*"))
                .filter(s -> !s.isBlank())
                .forEach(patterns::add);
        if (baseUrl != null && !baseUrl.isBlank()) {
            String normalized = baseUrl.replaceAll("/+$", "");
            if (!patterns.contains(normalized)) {
                patterns.add(normalized);
            }
        }
        for (String defaultPattern : List.of(
                "http://localhost:*",
                "http://127.0.0.1:*",
                "https://paypulse-admin-liard.vercel.app",
                "https://*.vercel.app")) {
            if (!patterns.contains(defaultPattern)) {
                patterns.add(defaultPattern);
            }
        }
        this.allowedOriginPatterns = List.copyOf(patterns);
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOriginPatterns(allowedOriginPatterns);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setExposedHeaders(List.of("X-Request-Id", "Content-Disposition"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    /**
     * Allows HTTPS web origins (e.g. Vercel) to reach a local dev backend on
     * {@code http://localhost:8080} under Chrome's Private Network Access spec.
     */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public OncePerRequestFilter privateNetworkAccessFilter() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request,
                                            HttpServletResponse response,
                                            FilterChain filterChain) throws ServletException, IOException {
                if ("true".equalsIgnoreCase(request.getHeader("Access-Control-Request-Private-Network"))) {
                    response.setHeader("Access-Control-Allow-Private-Network", "true");
                }
                filterChain.doFilter(request, response);
            }
        };
    }
}
