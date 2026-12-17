package org.leon.authmodule.service.impl;

import lombok.extern.slf4j.Slf4j;
import org.leon.authmodule.service.EmailSender;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 本地开发未配置 163 邮箱授权码时的模拟发信通道（auth.mail.mock=true 时启用）。
 * 生产环境严禁开启 mock，避免验证码明文落入日志系统。
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "auth.mail", name = "mock", havingValue = "true")
public class MockEmailSender implements EmailSender {

    @Override
    public void sendRegisterCode(String toEmail, String code, int expireMinutes) {
        log.info("[邮件验证码-MOCK] to={} code={} expireMinutes={}（当前 auth.mail.mock=true，未真实连接 163 SMTP）",
                toEmail, code, expireMinutes);
    }

    @Override
    public void sendPasswordResetCode(String toEmail, String code, int expireMinutes) {
        log.info("[重置密码验证码-MOCK] to={} code={} expireMinutes={}（当前 auth.mail.mock=true，未真实连接 163 SMTP）",
                toEmail, code, expireMinutes);
    }
}
