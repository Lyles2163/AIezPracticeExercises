package org.leon.authmodule.pojo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 内部接口响应体：邮箱验证码校验与原子消费结果。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class InternalEmailCodeVerifyResp {
    private boolean ok;
    private String status;
    private String message;

    public static InternalEmailCodeVerifyResp success() {
        return new InternalEmailCodeVerifyResp(true, "OK", "验证通过");
    }

    public static InternalEmailCodeVerifyResp fail(String status, String message) {
        return new InternalEmailCodeVerifyResp(false, status, message);
    }
}
