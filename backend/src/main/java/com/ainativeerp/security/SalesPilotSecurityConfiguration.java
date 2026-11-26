package com.ainativeerp.security;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import com.ainativeerp.controller.sales.SalesOrderController;
import com.ainativeerp.controller.sales.SalesSnapshotController;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.mybatis.spring.annotation.MapperScan;

@Configuration(proxyBeanMethods = false)
@Profile("sqlserver & sales-pilot")
@EnableConfigurationProperties(SalesPilotSecurityConfiguration.Settings.class)
@MapperScan("com.ainativeerp.mapper.sales")
public class SalesPilotSecurityConfiguration {

    private static final AuthenticationEntryPoint UNAUTHENTICATED = (request, response, exception) -> {
        response.setStatus(401);
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        response.setContentLength(0);
    };

    @Bean
    SalesPilotAllowList salesPilotAllowList(Settings settings) {
        return SalesPilotAllowList.parse(settings.getAllowedIdentities());
    }

    @Bean
    JwtDecoder salesPilotJwtDecoder(Settings settings) {
        byte[] secret = requireSecret(settings.getJwtSecret());
        String issuer = requireText(settings.getJwtIssuer(), "erp.sales-pilot.jwt-issuer");
        String audience = requireText(settings.getJwtAudience(), "erp.sales-pilot.jwt-audience");
        SecretKey key = new SecretKeySpec(secret, "HmacSHA256");
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator<>(
                new RequiredExpiration(Duration.ofMinutes(5)),
                new JwtIssuerValidator(issuer),
                audienceValidator(audience)));
        return decoder;
    }

    @Bean
    @Order(1)
    SecurityFilterChain salesPilotFilterChain(HttpSecurity http, JwtDecoder salesPilotJwtDecoder) throws Exception {
        http
                .securityMatcher(SalesPilotSecurityConfiguration::isPilotRead)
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

    private static boolean isPilotRead(HttpServletRequest request) {
        if (!HttpMethod.GET.matches(request.getMethod())) {
            return false;
        }
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            uri = uri.substring(contextPath.length());
        }
        return SalesSnapshotController.LATEST_PATH.equals(uri)
                || SalesOrderController.LIST_PATH.equals(uri)
                || SalesOrderController.isFulfillmentPath(uri);
    }

    private static byte[] requireSecret(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("erp.sales-pilot.jwt-secret must be at least 32 UTF-8 bytes");
        }
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("erp.sales-pilot.jwt-secret must be at least 32 UTF-8 bytes");
        }
        return bytes;
    }

    private static String requireText(String value, String key) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(key + " must be set");
        }
        return value;
    }

    private static OAuth2TokenValidator<Jwt> audienceValidator(String expected) {
        return token -> {
            List<String> audience = token.getAudience();
            if (audience != null && audience.contains(expected)) {
                return OAuth2TokenValidatorResult.success();
            }
            return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "invalid audience", null));
        };
    }

    /**
     * 旧 JwtBearer 默认 ValidateLifetime，且 ClockSkew 为 5 分钟，RequireExpirationTime 为 true。
     */
    static final class RequiredExpiration implements OAuth2TokenValidator<Jwt> {

        private final JwtTimestampValidator timestamps;

        RequiredExpiration(Duration clockSkew) {
            this.timestamps = new JwtTimestampValidator(clockSkew);
        }

        @Override
        public OAuth2TokenValidatorResult validate(Jwt token) {
            if (token.getExpiresAt() == null) {
                return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "missing exp", null));
            }
            return timestamps.validate(token);
        }
    }

    @ConfigurationProperties(prefix = "erp.sales-pilot")
    public static class Settings {

        private String jwtSecret;
        private String jwtIssuer;
        private String jwtAudience;
        private String allowedIdentities;

        public String getJwtSecret() {
            return jwtSecret;
        }

        public void setJwtSecret(String jwtSecret) {
            this.jwtSecret = jwtSecret;
        }

        public String getJwtIssuer() {
            return jwtIssuer;
        }

        public void setJwtIssuer(String jwtIssuer) {
            this.jwtIssuer = jwtIssuer;
        }

        public String getJwtAudience() {
            return jwtAudience;
        }

        public void setJwtAudience(String jwtAudience) {
            this.jwtAudience = jwtAudience;
        }

        public String getAllowedIdentities() {
            return allowedIdentities;
        }

        public void setAllowedIdentities(String allowedIdentities) {
            this.allowedIdentities = allowedIdentities;
        }
    }
}
