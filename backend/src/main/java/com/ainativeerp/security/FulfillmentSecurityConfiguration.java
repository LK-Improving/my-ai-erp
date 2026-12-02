package com.ainativeerp.security;

import com.ainativeerp.controller.fulfillment.FulfillmentPaths;
import jakarta.servlet.http.HttpServletRequest;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;

/**
 * 履约确认和 OrderFulfillment 状态。销售履约详情 GET 仍走销售只读链。
 */
@Configuration(proxyBeanMethods = false)
@Profile("postgres & sales-pilot & master-data-pilot")
@MapperScan("com.ainativeerp.mapper.fulfillment")
public class FulfillmentSecurityConfiguration {

    private static final AuthenticationEntryPoint UNAUTHENTICATED = (request, response, exception) -> {
        response.setStatus(401);
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        response.setContentLength(0);
    };

    @Bean
    @Order(0)
    SecurityFilterChain fulfillmentFilterChain(
            HttpSecurity http, JwtDecoder salesPilotJwtDecoder, PilotWriteAuthorizationManager writeAuthorization)
            throws Exception {
        http
                .securityMatcher(FulfillmentSecurityConfiguration::isFulfillment)
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .anonymous(AbstractHttpConfigurer::disable)
                .exceptionHandling(handler -> handler.authenticationEntryPoint(UNAUTHENTICATED))
                .authorizeHttpRequests(authorize -> authorize.anyRequest().access(writeAuthorization))
                .oauth2ResourceServer(oauth -> oauth
                        .authenticationEntryPoint(UNAUTHENTICATED)
                        .jwt(jwt -> jwt.decoder(salesPilotJwtDecoder)));
        return http.build();
    }

    private static boolean isFulfillment(HttpServletRequest request) {
        return FulfillmentPaths.matches(request.getMethod(), AuditSecurityConfiguration.path(request));
    }
}
