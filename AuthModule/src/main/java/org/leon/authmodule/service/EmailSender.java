package org.leon.authmodule.service;

/**
 * 邮箱验证码投递通道抽象。
 * 生产走 163 SMTP（{@link org.leon.authmodule.service.impl.Smtp163EmailSender}），
 * 本地未配置授权码时可通过 auth.mail.mock=true 切换到 MockEmailSender。
 */
public interface EmailSender {

    void sendRegisterCode(String toEmail, String code, int expireMinutes);

    void sendPasswordResetCode(String toEmail, String code, int expireMinutes);
}
