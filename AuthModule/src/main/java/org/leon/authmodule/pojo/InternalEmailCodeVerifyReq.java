package org.leon.authmodule.pojo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 内部接口请求体：校验并消费指定邮箱的 6 位验证码（供 UserModule 绑定邮箱使用）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class InternalEmailCodeVerifyReq {
    private String email;
    private String code;
}
