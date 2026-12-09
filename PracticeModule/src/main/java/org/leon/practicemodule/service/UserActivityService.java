package org.leon.practicemodule.service;

import org.leon.practicemodule.pojo.vo.UserActivityVO;

public interface UserActivityService {

    /** 查询个人学习热力图与总览统计。year 为 null 时返回近一年（365 天）。 */
    UserActivityVO getUserActivity(Long userId, Integer year);
}
