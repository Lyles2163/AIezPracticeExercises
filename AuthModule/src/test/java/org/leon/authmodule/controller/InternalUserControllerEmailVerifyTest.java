package org.leon.authmodule.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.authmodule.mapper.AuthMapper;
import org.leon.authmodule.service.EmailCodeService;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class InternalUserControllerEmailVerifyTest {

    @Test
    @DisplayName("POST /auth/internal/email-code/verify-consume 校验通过后原子消费验证码")
    void verifiesAndConsumesEmailCode() throws Exception {
        AuthMapper authMapper = mock(AuthMapper.class);
        EmailCodeService emailCodeService = mock(EmailCodeService.class);
        when(emailCodeService.verifyCode("alice@163.com", "654321"))
                .thenReturn(EmailCodeService.VerifyResult.OK);
        when(emailCodeService.consumeCode("alice@163.com", "654321")).thenReturn(true);

        MockMvc mockMvc = MockMvcBuilders
                .standaloneSetup(new InternalUserController(authMapper, emailCodeService))
                .build();

        mockMvc.perform(post("/auth/internal/email-code/verify-consume")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@163.com\",\"code\":\"654321\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.status").value("OK"));

        verify(emailCodeService).verifyCode("alice@163.com", "654321");
        verify(emailCodeService).consumeCode("alice@163.com", "654321");
    }

    @Test
    @DisplayName("POST /auth/internal/email-code/verify-consume 验证码错误或超限时拒绝且不消费")
    void rejectsInvalidOrLockedEmailCode() throws Exception {
        AuthMapper authMapper = mock(AuthMapper.class);
        EmailCodeService emailCodeService = mock(EmailCodeService.class);
        when(emailCodeService.verifyCode("alice@163.com", "000000"))
                .thenReturn(EmailCodeService.VerifyResult.TOO_MANY_ATTEMPTS);

        MockMvc mockMvc = MockMvcBuilders
                .standaloneSetup(new InternalUserController(authMapper, emailCodeService))
                .build();

        mockMvc.perform(post("/auth/internal/email-code/verify-consume")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@163.com\",\"code\":\"000000\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.status").value("TOO_MANY_ATTEMPTS"));

        verify(emailCodeService, never()).consumeCode(anyString(), anyString());
    }
}
