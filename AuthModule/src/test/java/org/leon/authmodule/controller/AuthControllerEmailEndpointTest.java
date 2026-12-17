package org.leon.authmodule.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.authmodule.pojo.RegisterRequest;
import org.leon.authmodule.pojo.ResetPasswordRequest;
import org.leon.authmodule.pojo.Result;
import org.leon.authmodule.service.AuthService;
import org.leon.authmodule.service.EmailCodeService;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthControllerEmailEndpointTest {

    private MockMvc mockMvc;
    private EmailCodeService emailCodeService;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        AuthController controller = new AuthController();
        emailCodeService = mock(EmailCodeService.class);
        authService = mock(AuthService.class);
        ReflectionTestUtils.setField(controller, "emailCodeService", emailCodeService);
        ReflectionTestUtils.setField(controller, "AuthService", authService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    @DisplayName("POST /auth/email/send-code 接收邮箱并返回冷却与有效期")
    void sendEmailCodeEndpointReturnsCooldownPayload() throws Exception {
        when(emailCodeService.sendRegisterCode(eq("user@163.com"), anyString()))
                .thenReturn(Result.success(Map.of("cooldownSeconds", 60, "expireSeconds", 300)));

        mockMvc.perform(post("/auth/email/send-code")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@163.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(1))
                .andExpect(jsonPath("$.data.cooldownSeconds").value(60))
                .andExpect(jsonPath("$.data.expireSeconds").value(300));
    }

    @Test
    @DisplayName("POST /auth/register 正确反序列化 email 与 emailCode 并透传给 AuthService")
    void registerEndpointPassesEmailAndEmailCode() throws Exception {
        when(authService.register(any(RegisterRequest.class))).thenReturn(Result.success("注册成功"));

        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice01\",\"password\":\"password123\",\"email\":\"alice@163.com\",\"emailCode\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(1))
                .andExpect(jsonPath("$.data").value("注册成功"));

        RegisterRequest expected = new RegisterRequest();
        expected.setUsername("alice01");
        expected.setPassword("password123");
        expected.setEmail("alice@163.com");
        expected.setEmailCode("123456");
        verify(authService).register(expected);
    }

    @Test
    @DisplayName("POST /auth/password/send-code 发送重置密码邮箱验证码")
    void sendResetPasswordCodeEndpointReturnsCooldownPayload() throws Exception {
        when(emailCodeService.sendPasswordResetCode(eq("user@163.com"), anyString()))
                .thenReturn(Result.success(Map.of("cooldownSeconds", 60, "expireSeconds", 300)));

        mockMvc.perform(post("/auth/password/send-code")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@163.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(1))
                .andExpect(jsonPath("$.data.cooldownSeconds").value(60))
                .andExpect(jsonPath("$.data.expireSeconds").value(300));
    }

    @Test
    @DisplayName("POST /auth/password/reset 反序列化邮箱、验证码与新密码并交由 AuthService 处理")
    void resetPasswordEndpointForwardsRequest() throws Exception {
        when(authService.resetPasswordByEmail(any(ResetPasswordRequest.class)))
                .thenReturn(Result.success(Map.of("username", "alice01", "message", "密码重置成功，请使用新密码登录")));

        mockMvc.perform(post("/auth/password/reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@163.com\",\"emailCode\":\"654321\",\"newPassword\":\"newPass1234\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(1))
                .andExpect(jsonPath("$.data.username").value("alice01"));

        ResetPasswordRequest expected = new ResetPasswordRequest();
        expected.setEmail("alice@163.com");
        expected.setEmailCode("654321");
        expected.setNewPassword("newPass1234");
        verify(authService).resetPasswordByEmail(expected);
    }
}
