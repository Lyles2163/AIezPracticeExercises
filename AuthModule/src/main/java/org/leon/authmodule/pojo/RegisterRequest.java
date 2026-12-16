package org.leon.authmodule.pojo;

import lombok.Data;

/**
 * 注册请求：邮箱 + 163 SMTP 6 位邮箱验证码校验注册（保留 phone / smsCode 以兼容历史字段）。
 */
@Data
public class RegisterRequest {

    private String username;

    private String password;

    private String email;

    private String emailCode;

    private String phone;

    private String smsCode;
}
