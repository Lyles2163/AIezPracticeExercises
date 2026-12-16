package org.leon.authmodule.pojo;

import lombok.Data;

/**
 * 前端 OAuth 回调页提交给后端换取 JWT 的参数。
 */
@Data
public class OAuthCallbackRequest {

    private String code;

    private String state;
}
