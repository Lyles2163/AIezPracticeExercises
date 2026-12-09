package org.leon.practicemodule.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.commonjwt.pojo.Result;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.leon.practicemodule.pojo.vo.UserActivityVO;
import org.leon.practicemodule.service.UserActivityService;
import org.leon.practicemodule.service.UserIdentityService;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

class PracticeStatsControllerTest {

    private final UserActivityService activityService = mock(UserActivityService.class);
    private final UserIdentityService identity = mock(UserIdentityService.class);
    private final PracticeStatsController controller =
            new PracticeStatsController(activityService, identity);

    @Test
    @DisplayName("通过 X-User-Name 换取 userId 并返回 Result.success")
    void returnsActivityWrappedInResult() {
        when(identity.resolveUserId("test918")).thenReturn(12L);
        UserActivityVO vo = new UserActivityVO();
        vo.setYear(2026);
        when(activityService.getUserActivity(12L, 2026)).thenReturn(vo);

        Result<UserActivityVO> res = controller.activity("test918", 2026);

        assertEquals(1, res.getCode());
        assertSame(vo, res.getData());
    }

    @Test
    @DisplayName("身份解析失败时直接透传异常")
    void propagatesIdentityError() {
        when(identity.resolveUserId("ghost"))
                .thenThrow(new PracticeException(PracticeErrorCode.IDENTITY_MISSING, "用户身份不存在"));

        PracticeException ex = assertThrows(PracticeException.class,
                () -> controller.activity("ghost", null));
        assertEquals(PracticeErrorCode.IDENTITY_MISSING, ex.errorCode());
        verify(activityService, never()).getUserActivity(anyLong(), any());
    }
}
