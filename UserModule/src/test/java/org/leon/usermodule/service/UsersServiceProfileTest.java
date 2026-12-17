package org.leon.usermodule.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.usermodule.feign.AuthModuleClient;
import org.leon.usermodule.mapper.UserProfileExtMapper;
import org.leon.usermodule.mapper.UserProfileRow;
import org.leon.usermodule.mapper.UsersMapper;
import org.leon.usermodule.pojo.InternalEmailCodeVerifyReq;
import org.leon.usermodule.pojo.InternalEmailCodeVerifyResp;
import org.leon.usermodule.pojo.UserEmailBindReq;
import org.leon.usermodule.pojo.UserProfileUpdateReq;
import org.leon.usermodule.pojo.vo.UserMeVO;
import org.leon.usermodule.service.impl.UsersServiceImpl;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UsersServiceProfileTest {

    private final UsersMapper mapper = mock(UsersMapper.class);
    private final UserProfileExtMapper extMapper = mock(UserProfileExtMapper.class);
    private final UserAvatarStorage avatarStorage = mock(UserAvatarStorage.class);
    private final AuthModuleClient authModuleClient = mock(AuthModuleClient.class);

    private UsersServiceImpl createService() {
        UsersServiceImpl service = new UsersServiceImpl();
        ReflectionTestUtils.setField(service, "usersMapper", mapper);
        ReflectionTestUtils.setField(service, "userProfileExtMapper", extMapper);
        ReflectionTestUtils.setField(service, "userAvatarStorage", avatarStorage);
        ReflectionTestUtils.setField(service, "authModuleClient", authModuleClient);
        return service;
    }

    @Test
    @DisplayName("userId 未命中时回退按 username 查询并转换时间戳与扩展字段")
    void fallsBackToUsernameAndConvertsDates() {
        UsersServiceImpl service = createService();
        when(mapper.selectProfileById(99L)).thenReturn(null);
        UserProfileRow row = new UserProfileRow();
        row.setUserId(12L);
        row.setUsername("test918");
        row.setRoleId("USER");
        row.setStatus(1);
        row.setPhone("13631155285");
        row.setEmail("test918@163.com");
        row.setCreatedAt(new Date(1700000000000L));
        row.setLastLoginAt(new Date(1730000000000L));
        row.setLastLoginIp("127.0.0.1");
        row.setNickname("小莱");
        row.setSchool("广东东软学院");
        row.setAvatarUrl("/user/avatar/12_abcdef0123456789.png");
        when(mapper.selectProfileByUsername("test918")).thenReturn(row);

        UserMeVO vo = service.getProfile(99L, " test918 ");

        assertNotNull(vo);
        assertEquals(12L, vo.getUserId());
        assertEquals("test918@163.com", vo.getEmail());
        assertEquals("小莱", vo.getNickname());
        assertEquals("广东东软学院", vo.getSchool());
        assertEquals("/user/avatar/12_abcdef0123456789.png", vo.getAvatarUrl());
    }

    @Test
    @DisplayName("更新资料校验非法手机号并支持正常写入扩展表")
    void validatesPhoneAndUpsertsExtProfile() {
        UsersServiceImpl service = createService();
        UserProfileRow existing = new UserProfileRow();
        existing.setUserId(10L);
        existing.setUsername("test918");
        when(mapper.selectProfileById(10L)).thenReturn(existing);

        UserProfileUpdateReq badReq = new UserProfileUpdateReq();
        badReq.setPhone("12345");
        assertThrows(IllegalArgumentException.class, () -> service.updateProfile(10L, "test918", badReq));

        UserProfileUpdateReq okReq = new UserProfileUpdateReq();
        okReq.setNickname("  新昵称  ");
        okReq.setBio("每日精进");
        okReq.setSchool("广东东软学院");
        okReq.setMajor("软件工程");
        okReq.setPhone("13631155285");
        when(mapper.countPhoneOwnedByOther("13631155285", 10L)).thenReturn(0L);

        service.updateProfile(10L, "test918", okReq);

        verify(extMapper).upsertProfileExt(10L, "新昵称", "每日精进", "广东东软学院", "软件工程");
        verify(mapper).updatePhone(10L, "13631155285");
    }

    @Test
    @DisplayName("绑定邮箱校验格式、唯一性与验证码并在通过后写入 users_dev.email")
    void bindsEmailAfterCodeVerification() {
        UsersServiceImpl service = createService();
        UserProfileRow existing = new UserProfileRow();
        existing.setUserId(1L);
        existing.setUsername("admin");
        existing.setRoleId("ADMIN");
        existing.setStatus(1);
        UserProfileRow updated = new UserProfileRow();
        updated.setUserId(1L);
        updated.setUsername("admin");
        updated.setRoleId("ADMIN");
        updated.setStatus(1);
        updated.setEmail("admin@163.com");

        when(mapper.selectProfileById(1L)).thenReturn(existing, existing, existing, updated);
        when(mapper.countEmailOwnedByOther("admin@163.com", 1L)).thenReturn(0L);
        when(mapper.updateEmail(1L, "admin@163.com")).thenReturn(1);
        when(authModuleClient.verifyAndConsumeEmailCode(new InternalEmailCodeVerifyReq("admin@163.com", "000000")))
                .thenReturn(new InternalEmailCodeVerifyResp(false, "INVALID_OR_EXPIRED", "邮箱验证码错误或已过期"));
        when(authModuleClient.verifyAndConsumeEmailCode(new InternalEmailCodeVerifyReq("admin@163.com", "654321")))
                .thenReturn(new InternalEmailCodeVerifyResp(true, "OK", "验证通过"));

        UserEmailBindReq badEmail = new UserEmailBindReq();
        badEmail.setEmail("not-an-email");
        badEmail.setEmailCode("654321");
        assertThrows(IllegalArgumentException.class, () -> service.bindEmail(1L, "admin", badEmail));

        UserEmailBindReq wrongCode = new UserEmailBindReq();
        wrongCode.setEmail("Admin@163.com");
        wrongCode.setEmailCode("000000");
        IllegalArgumentException codeErr = assertThrows(
                IllegalArgumentException.class, () -> service.bindEmail(1L, "admin", wrongCode));
        assertEquals("邮箱验证码错误或已过期", codeErr.getMessage());
        verify(mapper, never()).updateEmail(anyLong(), anyString());

        UserEmailBindReq okReq = new UserEmailBindReq();
        okReq.setEmail("  Admin@163.com  ");
        okReq.setEmailCode("654321");
        UserMeVO vo = service.bindEmail(1L, "admin", okReq);

        verify(mapper).updateEmail(1L, "admin@163.com");
        assertEquals("admin@163.com", vo.getEmail());
    }

    @Test
    @DisplayName("updateEmail 影响行数为 0 或回读未落库时拒绝伪造成功")
    void rejectsWhenUpdateEmailDoesNotPersistToDatabase() {
        UsersServiceImpl service = createService();
        UserProfileRow existing = new UserProfileRow();
        existing.setUserId(10L);
        existing.setUsername("test918");
        existing.setRoleId("1");
        existing.setStatus(1);

        when(mapper.selectProfileById(10L)).thenReturn(existing);
        when(mapper.countEmailOwnedByOther("real@qq.com", 10L)).thenReturn(0L);
        when(authModuleClient.verifyAndConsumeEmailCode(new InternalEmailCodeVerifyReq("real@qq.com", "123456")))
                .thenReturn(new InternalEmailCodeVerifyResp(true, "OK", "验证通过"));
        when(mapper.updateEmail(10L, "real@qq.com")).thenReturn(0);

        UserEmailBindReq req = new UserEmailBindReq();
        req.setEmail("real@qq.com");
        req.setEmailCode("123456");

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class, () -> service.bindEmail(10L, "test918", req));
        assertTrue(ex.getMessage().contains("写入数据库失败"));

        when(mapper.updateEmail(10L, "real@qq.com")).thenReturn(1);
        UserProfileRow stale = new UserProfileRow();
        stale.setUserId(10L);
        stale.setUsername("test918");
        stale.setEmail(null);
        when(mapper.selectProfileById(10L)).thenReturn(existing, stale);

        IllegalArgumentException verifyEx = assertThrows(
                IllegalArgumentException.class, () -> service.bindEmail(10L, "test918", req));
        assertTrue(verifyEx.getMessage().contains("校验失败"));
    }
}
