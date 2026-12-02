package com.ainativeerp.controller.auth;

import java.io.IOException;

import com.ainativeerp.model.masterdata.vo.MasterDataResponse;
import com.ainativeerp.service.auth.LoginService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@Controller
@Profile("postgres & sales-pilot")
public class AuthController {

    public static final String LOGIN_PATH = "/api/auth/login";
    public static final String ME_PATH = "/api/auth/me";

    private static final String JSON_UTF8 = "application/json; charset=utf-8";

    private final LoginService loginService;
    private final ObjectMapper objectMapper;

    public AuthController(LoginService loginService, ObjectMapper objectMapper) {
        this.loginService = loginService;
        this.objectMapper = objectMapper;
    }

    @PostMapping(LOGIN_PATH)
    void login(@RequestBody(required = false) LoginBody body, HttpServletResponse response) throws IOException {
        try {
            String username = body == null ? null : body.username();
            String password = body == null ? null : body.password();
            write(response, 200, MasterDataResponse.ok(loginService.login(username, password)));
        } catch (LoginService.Rejected ex) {
            write(response, 401, MasterDataResponse.fail("用户名或密码错误", "AUTH_FAILED"));
        }
    }

    @GetMapping(ME_PATH)
    void me(JwtAuthenticationToken authentication, HttpServletResponse response) throws IOException {
        try {
            write(response, 200, MasterDataResponse.ok(loginService.currentUser(authentication.getToken())));
        } catch (LoginService.Rejected ex) {
            write(response, 401, MasterDataResponse.fail("登录已失效，请重新登录", "AUTH_FAILED"));
        }
    }

    private void write(HttpServletResponse response, int status, Object body) throws IOException {
        byte[] json = objectMapper.writeValueAsBytes(body);
        response.setStatus(status);
        response.setHeader(HttpHeaders.CONTENT_TYPE, JSON_UTF8);
        response.setContentLength(json.length);
        response.getOutputStream().write(json);
        response.flushBuffer();
    }

    public record LoginBody(String username, String password) {
    }
}
