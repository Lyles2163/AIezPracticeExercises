package org.leon.authmodule.service.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.authmodule.config.OAuthProperties;
import org.leon.authmodule.pojo.OAuthProvider;
import org.leon.authmodule.pojo.OAuthUserProfile;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlipayOAuthClientTest {

    private static KeyPair generateRsaKeyPair() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        return gen.generateKeyPair();
    }

    private static OAuthProperties.ProviderConfig config(KeyPair kp, boolean sandbox) {
        OAuthProperties.ProviderConfig cfg = new OAuthProperties.ProviderConfig();
        cfg.setClientId("2021004123456789");
        cfg.setClientSecret(Base64.getEncoder().encodeToString(kp.getPrivate().getEncoded()));
        cfg.setRedirectUri("http://localhost:5173/oauth/callback/alipay");
        cfg.setSandbox(sandbox);
        return cfg;
    }

    @Test
    @DisplayName("构造支付宝授权链接：区分正式环境与沙箱环境域名，携带 app_id、auth_user、redirect_uri 与 state")
    void buildAuthorizeUrlShouldSupportProdAndSandbox() throws Exception {
        KeyPair kp = generateRsaKeyPair();
        AlipayOAuthClient client = new AlipayOAuthClient((u, p) -> "{}");

        String prodUrl = client.buildAuthorizeUrl(config(kp, false), "st-prod");
        String sandboxUrl = client.buildAuthorizeUrl(config(kp, true), "st-sb");

        assertTrue(prodUrl.startsWith("https://openauth.alipay.com/oauth2/publicAppAuthorize.htm?"));
        assertTrue(prodUrl.contains("app_id=2021004123456789"));
        assertTrue(prodUrl.contains("scope=auth_user"));
        assertTrue(prodUrl.contains("state=st-prod"));
        assertTrue(sandboxUrl.startsWith("https://openauth-sandbox.dl.alipaydev.com/oauth2/publicAppAuthorize.htm?"));
    }

    @Test
    @DisplayName("RSA2 签名换取支付宝 token（兼容新版 open_id）并拉取昵称与头像，且签名可通过对应公钥验签")
    void fetchUserProfileShouldSignWithRsa2AndParseOpenIdAndProfile() throws Exception {
        KeyPair kp = generateRsaKeyPair();
        List<Map<String, String>> capturedParams = new ArrayList<>();

        AlipayOAuthClient client = new AlipayOAuthClient((url, params) -> {
            assertEquals("https://openapi.alipay.com/gateway.do?charset=utf-8", url);
            capturedParams.add(new TreeMap<>(params));
            String method = params.get("method");
            if ("alipay.system.oauth.token".equals(method)) {
                assertEquals("authorization_code", params.get("grant_type"));
                assertEquals("ali-auth-code", params.get("code"));
                return "{\"alipay_system_oauth_token_response\":{\"access_token\":\"ali_tok_1\",\"open_id\":\"074a1CcTG1LelxKe4xQC0zgNdId0nxi95b5lsNpazWYoCo5\"}}";
            }
            if ("alipay.user.info.share".equals(method)) {
                assertEquals("ali_tok_1", params.get("auth_token"));
                return "{\"alipay_user_info_share_response\":{\"code\":\"10000\",\"msg\":\"Success\",\"nick_name\":\"蓝鲸同学\",\"avatar\":\"https://tfs.alipayobjects.com/a.jpg\"}}";
            }
            throw new AssertionError("未知支付宝接口: " + method);
        });

        OAuthUserProfile profile = client.fetchUserProfile(config(kp, false), "ali-auth-code");

        assertEquals(OAuthProvider.ALIPAY, profile.provider());
        assertEquals("074a1CcTG1LelxKe4xQC0zgNdId0nxi95b5lsNpazWYoCo5", profile.providerUid());
        assertEquals("蓝鲸同学", profile.nickname());
        assertEquals("https://tfs.alipayobjects.com/a.jpg", profile.avatarUrl());

        // 用生成的公钥真实校验 AlipayOAuthClient 发出的 SHA256withRSA 签名
        assertEquals(2, capturedParams.size());
        for (Map<String, String> req : capturedParams) {
            String sign = req.remove("sign");
            assertEquals("RSA2", req.get("sign_type"));
            String content = req.entrySet().stream()
                    .filter(e -> e.getValue() != null && !e.getValue().isBlank())
                    .map(e -> e.getKey() + "=" + e.getValue())
                    .collect(Collectors.joining("&"));
            Signature verifier = Signature.getInstance("SHA256withRSA");
            verifier.initVerify(kp.getPublic());
            verifier.update(content.getBytes(StandardCharsets.UTF_8));
            assertTrue(verifier.verify(Base64.getDecoder().decode(sign)), "RSA2 签名必须通过对应公钥验签");
        }
    }

    @Test
    @DisplayName("支付宝兼容旧版 user_id，且 user.info.share 异常时降级放行登录")
    void fetchUserProfileShouldFallbackToLegacyUserIdAndDegradeOnInfoError() throws Exception {
        KeyPair kp = generateRsaKeyPair();
        AlipayOAuthClient client = new AlipayOAuthClient((url, params) -> {
            assertEquals("https://openapi-sandbox.dl.alipaydev.com/gateway.do?charset=utf-8", url);
            if ("alipay.system.oauth.token".equals(params.get("method"))) {
                return "{\"alipay_system_oauth_token_response\":{\"access_token\":\"ali_tok_2\",\"user_id\":\"2088102146225135\"}}";
            }
            throw new RuntimeException("user info share unavailable");
        });

        OAuthUserProfile profile = client.fetchUserProfile(config(kp, true), "code-legacy");

        assertEquals("2088102146225135", profile.providerUid());
        assertNull(profile.nickname());
        assertNull(profile.avatarUrl());
    }

    @Test
    @DisplayName("支付宝换 token 返回 error_response 时抛出包含 sub_msg 的异常")
    void fetchUserProfileShouldFailOnAlipayErrorResponse() throws Exception {
        KeyPair kp = generateRsaKeyPair();
        AlipayOAuthClient client = new AlipayOAuthClient((url, params) ->
                "{\"error_response\":{\"code\":\"40002\",\"msg\":\"Invalid Arguments\",\"sub_code\":\"isv.code-invalid\",\"sub_msg\":\"授权码code无效\"}}");

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> client.fetchUserProfile(config(kp, false), "expired"));
        assertTrue(ex.getMessage().contains("授权码code无效"));
    }
}
