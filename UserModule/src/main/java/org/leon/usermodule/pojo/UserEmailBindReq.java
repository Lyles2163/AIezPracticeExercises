package org.leon.usermodule.pojo;

import lombok.Data;

/** POST /user/email/bind 当前登录用户绑定邮箱请求体 */
@Data
public class UserEmailBindReq {
    private String email;
    private String emailCode;
}
