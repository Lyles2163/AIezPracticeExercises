package org.leon.usermodule.mapper;

import lombok.Data;

import java.util.Date;

/** users_dev + user_profile_ext 联合档案读投影行 */
@Data
public class UserProfileRow {
    private Long userId;
    private String username;
    private String roleId;
    private Integer status;
    private String phone;
    private String email;
    private Date createdAt;
    private Date lastLoginAt;
    private String lastLoginIp;
    private String nickname;
    private String bio;
    private String school;
    private String major;
    private String avatarUrl;
}
