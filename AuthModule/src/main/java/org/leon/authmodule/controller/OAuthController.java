package org.leon.authmodule.controller;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.leon.authmodule.pojo.OAuthCallbackRequest;
import org.leon.authmodule.pojo.Result;
import org.leon.authmodule.service.OAuthLoginService;
import org.leon.authmodule.util.IpUtil;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 第三方 OAuth2（GitHub / QQ）登录接口。
 * /auth/oauth/** 已在 SecurityConfig 与网关白名单放行。
 */
@Slf4j
@RestController
@RequestMapping("/auth/oauth")
@RequiredArgsConstructor
public class OAuthController {

    private final OAuthLoginService oauthLoginService;

    /** 获取第三方授权页 URL（含后端签发的一次性防 CSRF state；支持多回调白名单按当前站点匹配） */
    @GetMapping("/{provider}/authorize-url")
    public Result authorizeUrl(@PathVariable String provider,
                               @RequestParam(required = false) String redirectUri) {
        try {
            return Result.success(oauthLoginService.createAuthorizeUrl(provider, redirectUri));
        } catch (RuntimeException e) {
            log.warn("[OAuth 登录] 生成授权地址失败 provider={}: {}", provider, e.getMessage());
            return Result.error(e.getMessage() != null ? e.getMessage() : "发起第三方登录失败，请稍后重试");
        }
    }

    /** 前端回调页提交 code 与 state 换取本地 JWT 登录态 */
    @PostMapping("/{provider}/callback")
    public Result callback(@PathVariable String provider,
                           @RequestBody(required = false) OAuthCallbackRequest body,
                           HttpServletRequest request) {
        try {
            String code = body == null ? null : body.getCode();
            String state = body == null ? null : body.getState();
            return Result.success(oauthLoginService.handleCallback(provider, code, state, IpUtil.getClientIp(request)));
        } catch (RuntimeException e) {
            log.warn("[OAuth 登录] 回调登录失败 provider={}: {}", provider, e.getMessage());
            return Result.error(e.getMessage() != null ? e.getMessage() : "第三方登录失败，请重新授权");
        }
    }
}
