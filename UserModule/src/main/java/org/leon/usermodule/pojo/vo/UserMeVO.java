package org.leon.usermodule.pojo.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 当前登录用户的完整档案视图（GET / PUT /user/profile），时间戳统一用 epoch 毫秒。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class UserMeVO {
    private Long userId;
    private String username;
    private String roleId;
    private Integer status;
    private String phone;
    private String email;
    private Long createdAt;
    private Long lastLoginAt;
    private String lastLoginIp;
    private String nickname;
    private String bio;
    private String school;
    private String major;
    private String avatarUrl;
}
