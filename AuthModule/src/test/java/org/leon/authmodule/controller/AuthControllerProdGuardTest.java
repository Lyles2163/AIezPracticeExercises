package org.leon.authmodule.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AuthControllerProdGuardTest {

    @Test
    @DisplayName("prod 环境下遗留测试登录接口应返回 404，防止签发测试 ADMIN Token")
    void rejectsLegacyTestEndpointsInProdProfile() {
        AuthController controller = new AuthController();
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");
        ReflectionTestUtils.setField(controller, "environment", prodEnv);

        ResponseStatusException ex1 = assertThrows(ResponseStatusException.class, controller::testLogin);
        ResponseStatusException ex2 = assertThrows(ResponseStatusException.class, controller::testLogin2);
        ResponseStatusException ex3 = assertThrows(ResponseStatusException.class, controller::testGetClaimsFromToke);

        assertEquals(HttpStatus.NOT_FOUND, ex1.getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, ex2.getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, ex3.getStatusCode());
    }
}
