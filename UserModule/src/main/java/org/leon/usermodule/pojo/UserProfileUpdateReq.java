package org.leon.usermodule.pojo;

import lombok.Data;

/** PUT /user/profile 用户自助编辑个人档案请求体 */
@Data
public class UserProfileUpdateReq {
    private String nickname;
    private String bio;
    private String school;
    private String major;
    private String phone;
}
