package org.leon.authmodule.service;

/**
 * Cloudflare Turnstile 服务端令牌校验服务。
 */
public interface TurnstileVerifyService {

    String HEADER_NAME = "X-Turnstile-Token";

    String ACTION_LOGIN = "login";
    String ACTION_REGISTER = "register";
    String ACTION_PASSWORD_RESET = "password-reset";

    /**
     * 校验客户端通过 X-Turnstile-Token 请求头提交的 Turnstile 令牌。
     *
     * @param token          请求头中的令牌，可为 null/空串
     * @param expectedAction 预期业务场景（login / register / password-reset）
     * @param clientIp       客户端真实 IP，用于传递给 Cloudflare remoteip 辅助风控
     * @return 校验结果
     */
    VerifyResult verify(String token, String expectedAction, String clientIp);

    record VerifyResult(boolean passed, boolean verifiedByCloudflare, String errorMessage) {

        public static VerifyResult passedVerified() {
            return new VerifyResult(true, true, null);
        }

        public static VerifyResult passedBypassed() {
            return new VerifyResult(true, false, null);
        }

        public static VerifyResult rejected(String errorMessage) {
            return new VerifyResult(false, false, errorMessage);
        }
    }
}
