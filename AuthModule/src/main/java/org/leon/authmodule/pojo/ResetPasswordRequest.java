package org.leon.authmodule.pojo;

import lombok.Data;

/** POST /auth/password/reset 忘记密码（邮箱验证码重置）请求体 */
@Data
public class ResetPasswordRequest {
    private String email;
    private String emailCode;
    private String newPassword;
}
