package org.leon.usermodule.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.usermodule.mapper.UserProfileExtMapper;
import org.leon.usermodule.mapper.UserProfileRow;
import org.leon.usermodule.mapper.UsersMapper;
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

    private UsersServiceImpl createService() {
        UsersServiceImpl service = new UsersServiceImpl();
        ReflectionTestUtils.setField(service, "usersMapper", mapper);
        ReflectionTestUtils.setField(service, "userProfileExtMapper", extMapper);
        ReflectionTestUtils.setField(service, "userAvatarStorage", avatarStorage);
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
}
