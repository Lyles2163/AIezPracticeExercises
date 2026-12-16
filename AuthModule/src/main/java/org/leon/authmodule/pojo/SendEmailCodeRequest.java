package org.leon.authmodule.pojo;

import lombok.Data;

/** 发送注册邮箱验证码请求体 */
@Data
public class SendEmailCodeRequest {

    private String email;
}
