package com.ainativeerp.security;

import com.ainativeerp.config.ChatSettings;
import com.ainativeerp.controller.chat.ChatPaths;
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
 * 聊天复用销售试点 JWT。匿名开发开关不放开看板分析。
 */
@Configuration(proxyBeanMethods = false)
@Profile("postgres & sales-pilot")
@MapperScan("com.ainativeerp.mapper.chat")
public class ChatSecurityConfiguration {

    private static final AuthenticationEntryPoint UNAUTHENTICATED = (request, response, exception) -> {
        response.setStatus(401);
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        response.setContentLength(0);
    };

    @Bean
    @Order(0)
    SecurityFilterChain chatFilterChain(
            HttpSecurity http, JwtDecoder salesPilotJwtDecoder, ChatSettings chatSettings) throws Exception {
        boolean anonymousAllowed = chatSettings.isAllowAnonymousDev();
        http
                .securityMatcher(ChatSecurityConfiguration::isChat)
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .anonymous(AbstractHttpConfigurer::disable)
                .exceptionHandling(handler -> handler.authenticationEntryPoint(UNAUTHENTICATED))
                .authorizeHttpRequests(authorize -> {
                    authorize.requestMatchers(request -> ChatPaths.isDashboardAnalysis(request.getMethod(), path(request)))
                            .authenticated();
                    if (anonymousAllowed) {
                        authorize.anyRequest().permitAll();
                    } else {
                        authorize.anyRequest().authenticated();
                    }
                })
                .oauth2ResourceServer(oauth -> oauth
                        .authenticationEntryPoint(UNAUTHENTICATED)
                        .jwt(jwt -> jwt.decoder(salesPilotJwtDecoder)));
        return http.build();
    }

    private static boolean isChat(HttpServletRequest request) {
        return ChatPaths.matches(request.getMethod(), path(request));
    }

    private static String path(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        return contextPath != null && uri.startsWith(contextPath) ? uri.substring(contextPath.length()) : uri;
    }
}
