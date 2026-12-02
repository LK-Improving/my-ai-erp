package com.ainativeerp.security;

import java.io.IOException;

import com.ainativeerp.controller.agent.AgentPaths;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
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
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ServletRequestPathUtils;

/**
 * Agent 事件与追踪鉴权。强制 JWT，复用销售试点的 JWT 解码器与允许名单，
 * 并将命中的大小写路径变体规范化给 Spring MVC 路由，避免混合大小写落入 500。
 */
@Configuration(proxyBeanMethods = false)
@Profile("postgres & sales-pilot")
@MapperScan("com.ainativeerp.mapper.agent")
public class AgentSecurityConfiguration {

    private static final AuthenticationEntryPoint UNAUTHENTICATED = (request, response, exception) -> {
        response.setStatus(401);
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        response.setContentLength(0);
    };

    @Bean
    @Order(0)
    SecurityFilterChain agentFilterChain(HttpSecurity http, JwtDecoder salesPilotJwtDecoder) throws Exception {
        http
                .securityMatcher(AgentSecurityConfiguration::isAgent)
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .anonymous(AbstractHttpConfigurer::disable)
                .exceptionHandling(handler -> handler.authenticationEntryPoint(UNAUTHENTICATED))
                .authorizeHttpRequests(authorize -> authorize.anyRequest().authenticated())
                .oauth2ResourceServer(oauth -> oauth
                        .authenticationEntryPoint(UNAUTHENTICATED)
                        .jwt(jwt -> jwt.decoder(salesPilotJwtDecoder)))
                .addFilterAfter(new CanonicalAgentPathFilter(), AuthorizationFilter.class);
        return http.build();
    }

    private static boolean isAgent(HttpServletRequest request) {
        return AgentPaths.matches(request.getMethod(), relativeUri(request));
    }

    private static String relativeUri(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            return uri.substring(contextPath.length());
        }
        return uri;
    }

    private static final class CanonicalAgentPathFilter extends OncePerRequestFilter {

        @Override
        protected void doFilterInternal(
                HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
                throws ServletException, IOException {
            String relative = relativeUri(request);
            String canonical = AgentPaths.canonicalize(request.getMethod(), relative);
            if (canonical == null || canonical.equals(relative)) {
                filterChain.doFilter(request, response);
                return;
            }
            String contextPath = request.getContextPath() == null ? "" : request.getContextPath();
            String fullCanonicalUri = contextPath + canonical;
            HttpServletRequest wrapped = new HttpServletRequestWrapper(request) {
                @Override
                public String getRequestURI() {
                    return fullCanonicalUri;
                }

                @Override
                public String getServletPath() {
                    return canonical;
                }
            };
            ServletRequestPathUtils.parseAndCache(wrapped);
            filterChain.doFilter(wrapped, response);
        }
    }
}
