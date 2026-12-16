package org.leon.usermodule.pojo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 调 AuthModule /auth/internal/email-code/verify-consume 的请求体 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class InternalEmailCodeVerifyReq {
    private String email;
    private String code;
}
