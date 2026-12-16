package org.leon.authmodule.service;

import org.leon.authmodule.pojo.Result;

/**
 * 邮箱注册验证码服务：负责格式归一化、发码频控、163 邮件投递以及验证码校验与原子消费。
 */
public interface EmailCodeService {

    enum VerifyResult {
        OK,
        INVALID_OR_EXPIRED,
        TOO_MANY_ATTEMPTS
    }

    String normalizeEmail(String rawEmail);

    boolean isValidEmail(String normalizedEmail);

    Result sendRegisterCode(String rawEmail, String clientIp);

    /** 校验验证码（失败累加错次，超限作废；成功暂不删除，避免用户名冲突白白消耗已验证的邮箱码） */
    VerifyResult verifyCode(String rawEmail, String rawCode);

    /** 原子消费并删除已校验通过的验证码 */
    boolean consumeCode(String rawEmail, String rawCode);
}
