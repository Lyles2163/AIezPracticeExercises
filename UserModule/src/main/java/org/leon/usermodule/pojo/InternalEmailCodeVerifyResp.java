package org.leon.usermodule.pojo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** AuthModule /auth/internal/email-code/verify-consume 的响应体 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class InternalEmailCodeVerifyResp {
    private boolean ok;
    private String status;
    private String message;
}
