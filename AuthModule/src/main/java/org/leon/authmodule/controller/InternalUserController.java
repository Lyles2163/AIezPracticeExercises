package org.leon.authmodule.controller;

import org.leon.authmodule.mapper.AuthMapper;
import org.leon.authmodule.pojo.InternalEmailCodeVerifyReq;
import org.leon.authmodule.pojo.InternalEmailCodeVerifyResp;
import org.leon.authmodule.pojo.Users;
import org.leon.authmodule.pojo.vo.UserProfileVO;
import org.leon.authmodule.service.EmailCodeService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 供 UserModule 通过 Feign 反查与校验邮箱验证码。直接返回 VO，不套 Result：
 * Result.data 声明为 Object，Jackson 会反序列化成 LinkedHashMap。
 */
@RestController
@RequestMapping("/auth/internal")
public class InternalUserController {

    private final AuthMapper authMapper;
    private final EmailCodeService emailCodeService;

    public InternalUserController(AuthMapper authMapper) {
        this(authMapper, null);
    }

    @Autowired
    public InternalUserController(AuthMapper authMapper, EmailCodeService emailCodeService) {
        this.authMapper = authMapper;
        this.emailCodeService = emailCodeService;
    }

    @GetMapping(value = "/users/{userId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<UserProfileVO> getUserProfile(@PathVariable Long userId) {
        Users users = authMapper.selectByUserId(userId);
        if (users == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(new UserProfileVO(
                users.getId(), users.getUsername(), users.getRoleId(), users.getStatus(),
                users.getPhone(), users.getLast_login_at(), users.getLast_login_ip()));
    }

    /**
     * 校验并原子消费邮箱 6 位验证码（供 UserModule 存量账号补绑邮箱时复用 AuthModule 发码体系）。
     */
    @PostMapping(value = "/email-code/verify-consume", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<InternalEmailCodeVerifyResp> verifyAndConsumeEmailCode(
            @RequestBody(required = false) InternalEmailCodeVerifyReq req) {
        if (emailCodeService == null) {
            return ResponseEntity.ok(InternalEmailCodeVerifyResp.fail("SERVICE_UNAVAILABLE", "邮箱验证码服务暂不可用"));
        }
        String email = req == null ? null : req.getEmail();
        String code = req == null ? null : req.getCode();
        EmailCodeService.VerifyResult verifyResult = emailCodeService.verifyCode(email, code);
        if (verifyResult == EmailCodeService.VerifyResult.TOO_MANY_ATTEMPTS) {
            return ResponseEntity.ok(InternalEmailCodeVerifyResp.fail("TOO_MANY_ATTEMPTS", "邮箱验证码错误次数过多，请重新获取"));
        }
        if (verifyResult != EmailCodeService.VerifyResult.OK) {
            return ResponseEntity.ok(InternalEmailCodeVerifyResp.fail("INVALID_OR_EXPIRED", "邮箱验证码错误或已过期"));
        }
        if (!emailCodeService.consumeCode(email, code)) {
            return ResponseEntity.ok(InternalEmailCodeVerifyResp.fail("INVALID_OR_EXPIRED", "邮箱验证码错误或已过期"));
        }
        return ResponseEntity.ok(InternalEmailCodeVerifyResp.success());
    }
}
