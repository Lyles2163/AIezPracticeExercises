package org.leon.authmodule.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.authmodule.service.RegisteredUserCountService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class UserCountEndpointTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private RegisteredUserCountService registeredUserCountService;

    @DisplayName("未登录也能查询注册人数，返回标准 Result 结构与 count 字段")
    @Test
    void userCountEndpointIsPubliclyReachable() throws Exception {
        when(registeredUserCountService.getRegisteredUserCount()).thenReturn(128L);

        mockMvc.perform(get("/auth/user-count"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(1))
                .andExpect(jsonPath("$.data.count").value(128));
    }
}
