package org.leon.authmodule.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.authmodule.pojo.LoginRequest;
import org.leon.authmodule.pojo.RegisterRequest;
import org.leon.authmodule.pojo.ResetPasswordRequest;
import org.leon.authmodule.pojo.Result;
import org.leon.authmodule.service.AuthService;
import org.leon.authmodule.service.TurnstileVerifyService;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthControllerTurnstileTest {

    private MockMvc mockMvc;
    private AuthService authService;
    private TurnstileVerifyService turnstileVerifyService;

    @BeforeEach
    void setUp() {
        AuthController controller = new AuthController();
        authService = mock(AuthService.class);
        turnstileVerifyService = mock(TurnstileVerifyService.class);
        ReflectionTestUtils.setField(controller, "AuthService", authService);
        ReflectionTestUtils.setField(controller, "turnstileVerifyService", turnstileVerifyService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    @DisplayName("POST /auth/login 校验失败时直接返回业务错误，不进入 AuthService")
    void loginShouldShortCircuitWhenTurnstileRejected() throws Exception {
        when(turnstileVerifyService.verify("bad-token", TurnstileVerifyService.ACTION_LOGIN, "203.0.113.5"))
                .thenReturn(TurnstileVerifyService.VerifyResult.rejected("人机验证未通过，请重新验证"));

        mockMvc.perform(post("/auth/login")
                        .header("X-Turnstile-Token", "bad-token")
                        .header("X-Forwarded-For", "203.0.113.5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice01\",\"password\":\"pass1234\",\"captchaKey\":\"k1\",\"captchaCode\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.msg").value("人机验证未通过，请重新验证"));

        verifyNoInteractions(authService);
    }

    @Test
    @DisplayName("POST /auth/login 移动端无 X-Turnstile-Token 放行后继续执行登录业务")
    void loginShouldProceedWhenTurnstileAllowsMissingHeader() throws Exception {
        when(turnstileVerifyService.verify(isNull(), eq(TurnstileVerifyService.ACTION_LOGIN), eq("203.0.113.6")))
                .thenReturn(TurnstileVerifyService.VerifyResult.passedBypassed());
        when(authService.login(any(LoginRequest.class), eq("203.0.113.6")))
                .thenReturn(Result.success(Map.of("token", "jwt-ok", "userName", "alice01")));

        mockMvc.perform(post("/auth/login")
                        .header("X-Forwarded-For", "203.0.113.6")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice01\",\"password\":\"pass1234\",\"captchaKey\":\"k1\",\"captchaCode\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(1))
                .andExpect(jsonPath("$.data.token").value("jwt-ok"));

        verify(authService).login(any(LoginRequest.class), eq("203.0.113.6"));
    }

    @Test
    @DisplayName("POST /auth/register 透传 X-Turnstile-Token 与 register action，拒签时不调用注册服务")
    void registerShouldVerifyTurnstileBeforeCallingAuthService() throws Exception {
        when(turnstileVerifyService.verify("reg-bad", TurnstileVerifyService.ACTION_REGISTER, "203.0.113.7"))
                .thenReturn(TurnstileVerifyService.VerifyResult.rejected("人机验证已失效，请重新验证"));

        mockMvc.perform(post("/auth/register")
                        .header("X-Turnstile-Token", "reg-bad")
                        .header("X-Forwarded-For", "203.0.113.7")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice01\",\"password\":\"password123\",\"email\":\"alice@163.com\",\"emailCode\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.msg").value("人机验证已失效，请重新验证"));

        verifyNoInteractions(authService);

        when(turnstileVerifyService.verify("reg-ok", TurnstileVerifyService.ACTION_REGISTER, "203.0.113.7"))
                .thenReturn(TurnstileVerifyService.VerifyResult.passedVerified());
        when(authService.register(any(RegisterRequest.class))).thenReturn(Result.success("注册成功"));

        mockMvc.perform(post("/auth/register")
                        .header("X-Turnstile-Token", "reg-ok")
                        .header("X-Forwarded-For", "203.0.113.7")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice01\",\"password\":\"password123\",\"email\":\"alice@163.com\",\"emailCode\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(1))
                .andExpect(jsonPath("$.data").value("注册成功"));

        verify(authService).register(any(RegisterRequest.class));
    }

    @Test
    @DisplayName("POST /auth/password/reset 透传 X-Turnstile-Token 与 password-reset action")
    void resetPasswordShouldVerifyTurnstileBeforeCallingAuthService() throws Exception {
        when(turnstileVerifyService.verify("reset-bad", TurnstileVerifyService.ACTION_PASSWORD_RESET, "203.0.113.9"))
                .thenReturn(TurnstileVerifyService.VerifyResult.rejected("人机验证场景不匹配，请重新验证"));

        mockMvc.perform(post("/auth/password/reset")
                        .header("X-Turnstile-Token", "reset-bad")
                        .header("X-Forwarded-For", "203.0.113.9")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@163.com\",\"emailCode\":\"654321\",\"newPassword\":\"newPass1234\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.msg").value("人机验证场景不匹配，请重新验证"));

        verifyNoInteractions(authService);

        when(turnstileVerifyService.verify("reset-ok", TurnstileVerifyService.ACTION_PASSWORD_RESET, "203.0.113.9"))
                .thenReturn(TurnstileVerifyService.VerifyResult.passedVerified());
        when(authService.resetPasswordByEmail(any(ResetPasswordRequest.class)))
                .thenReturn(Result.success(Map.of("username", "alice01", "message", "密码重置成功，请使用新密码登录")));

        mockMvc.perform(post("/auth/password/reset")
                        .header("X-Turnstile-Token", "reset-ok")
                        .header("X-Forwarded-For", "203.0.113.9")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@163.com\",\"emailCode\":\"654321\",\"newPassword\":\"newPass1234\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(1))
                .andExpect(jsonPath("$.data.username").value("alice01"));

        verify(authService).resetPasswordByEmail(any(ResetPasswordRequest.class));
    }
}
