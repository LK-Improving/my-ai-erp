package com.ainativeerp.security;

import com.ainativeerp.controller.auth.AuthController;
import jakarta.servlet.http.HttpServletRequest;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;

/**
 * 登录读 PostgreSQL。签发的令牌仍使用销售试点的同一套密钥，剩下的 .NET 接口可以继续验。
 */
@Configuration(proxyBeanMethods = false)
@Profile("postgres & sales-pilot")
@MapperScan("com.ainativeerp.mapper.auth")
public class AuthSecurityConfiguration {

    private static final AuthenticationEntryPoint UNAUTHENTICATED = (request, response, exception) -> {
        response.setStatus(401);
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        response.setContentLength(0);
    };

    @Bean
    @Order(-2)
    SecurityFilterChain loginFilterChain(HttpSecurity http) throws Exception {
        http
                .securityMatcher(AuthSecurityConfiguration::isLogin)
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll());
        return http.build();
    }

    @Bean
    @Order(-1)
    SecurityFilterChain currentUserFilterChain(HttpSecurity http, JwtDecoder salesPilotJwtDecoder) throws Exception {
        http
                .securityMatcher(AuthSecurityConfiguration::isCurrentUser)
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
                        .jwt(jwt -> jwt.decoder(salesPilotJwtDecoder)));
        return http.build();
    }

    private static boolean isLogin(HttpServletRequest request) {
        return HttpMethod.POST.matches(request.getMethod()) && AuthController.LOGIN_PATH.equals(path(request));
    }

    private static boolean isCurrentUser(HttpServletRequest request) {
        return HttpMethod.GET.matches(request.getMethod()) && AuthController.ME_PATH.equals(path(request));
    }

    private static String path(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            return uri.substring(contextPath.length());
        }
        return uri;
    }
}
