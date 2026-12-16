package org.leon.usermodule.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.usermodule.pojo.Result;
import org.leon.usermodule.pojo.UserProfileUpdateReq;
import org.leon.usermodule.pojo.vo.UserMeVO;
import org.leon.usermodule.service.UserAvatarStorage;
import org.leon.usermodule.service.UsersService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UserProfileControllerTest {

    private final UsersService usersService = mock(UsersService.class);
    private final UserAvatarStorage avatarStorage = mock(UserAvatarStorage.class);
    private final UserController controller = new UserController(usersService, avatarStorage);

    @Test
    @DisplayName("优先通过网关注入的 X-User-Id 返回当前用户档案")
    void returnsProfileByUserId() {
        UserMeVO vo = new UserMeVO(10L, "test918", "USER", 1, "13631155285", "test918@163.com",
                1700000000000L, 1730000000000L, "127.0.0.1",
                "Lyles", "保持热爱", "广东东软学院", "软件工程", "/user/avatar/10_abc.png");
        when(usersService.getProfile(10L, "test918")).thenReturn(vo);

        Result result = controller.profile(10L, "test918");

        assertEquals(1, result.getCode());
        assertSame(vo, result.getData());
    }

    @Test
    @DisplayName("缺少身份头或用户不存在时返回 code=0")
    void returnsErrorWhenProfileMissing() {
        when(usersService.getProfile(null, null)).thenReturn(null);

        Result result = controller.profile(null, null);

        assertEquals(0, result.getCode());
        assertNotNull(result.getMsg());
        assertNull(result.getData());
    }

    @Test
    @DisplayName("PUT /user/profile 更新个人资料并返回最新档案")
    void updatesUserProfile() {
        UserProfileUpdateReq req = new UserProfileUpdateReq();
        req.setNickname("小莱");
        req.setBio("冲刺秋招");
        UserMeVO updated = new UserMeVO(10L, "test918", "USER", 1, "13631155285", "test918@163.com",
                1700000000000L, 1730000000000L, "127.0.0.1",
                "小莱", "冲刺秋招", null, null, null);
        when(usersService.updateProfile(10L, "test918", req)).thenReturn(updated);

        Result result = controller.updateProfile(10L, "test918", req);

        assertEquals(1, result.getCode());
        assertSame(updated, result.getData());
    }

    @Test
    @DisplayName("POST /user/avatar 与 GET /user/avatar/{filename} 正常收发头像")
    void uploadsAndServesAvatar() {
        MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", new byte[]{1, 2, 3});
        when(usersService.updateAvatar(10L, "test918", file)).thenReturn("/user/avatar/10_abcdef0123456789.png");

        Result uploadRes = controller.uploadAvatar(10L, "test918", file);
        assertEquals(1, uploadRes.getCode());
        assertEquals(Map.of("avatarUrl", "/user/avatar/10_abcdef0123456789.png"), uploadRes.getData());

        when(avatarStorage.load("10_abcdef0123456789.png"))
                .thenReturn(new UserAvatarStorage.AvatarResource(new byte[]{9, 8}, "image/png"));
        ResponseEntity<byte[]> resp = controller.getAvatar("10_abcdef0123456789.png");
        assertEquals(HttpStatus.OK, resp.getStatusCode());
        assertArrayEquals(new byte[]{9, 8}, resp.getBody());
    }
}
