package org.leon.authmodule.service.impl;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.leon.authmodule.config.EmailCodeProperties;
import org.leon.authmodule.service.EmailSender;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;

/**
 * 通过 163 邮箱 SMTP（465 SSL）直接发送注册验证码邮件。
 * 注意：163 SMTP 强制要求邮件头 From 与授权登录账号 spring.mail.username 一致，否则返回 553。
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "auth.mail", name = "mock", havingValue = "false", matchIfMissing = true)
public class Smtp163EmailSender implements EmailSender {

    private final JavaMailSender mailSender;
    private final EmailCodeProperties properties;
    private final String mailUsername;
    private final String mailPassword;

    public Smtp163EmailSender(
            @Autowired(required = false) JavaMailSender mailSender,
            EmailCodeProperties properties,
            @Value("${spring.mail.username:}") String mailUsername,
            @Value("${spring.mail.password:}") String mailPassword) {
        this.mailSender = mailSender;
        this.properties = properties;
        this.mailUsername = mailUsername;
        this.mailPassword = mailPassword;
    }

    @Override
    public void sendRegisterCode(String toEmail, String code, int expireMinutes) {
        if (mailSender == null || isBlank(mailUsername) || isBlank(mailPassword)) {
            throw new IllegalStateException("发件邮箱未配置，请在环境变量或配置中心设置 MAIL_163_USERNAME 与 MAIL_163_PASSWORD");
        }

        String fromAddress = mailUsername.trim();
        String fromName = isBlank(properties.getFromName()) ? "EZ-Up" : properties.getFromName().trim();

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
            helper.setFrom(new InternetAddress(fromAddress, fromName, StandardCharsets.UTF_8.name()));
            helper.setTo(toEmail);
            helper.setSubject("【" + fromName + "】注册邮箱验证码");
            helper.setText(buildHtmlBody(fromName, code, expireMinutes), true);
            mailSender.send(message);
            log.info("[163邮件] 注册验证码已发送 to={}", maskEmail(toEmail));
        } catch (MessagingException | UnsupportedEncodingException e) {
            throw new MailSendException("构造验证码邮件失败: " + e.getMessage(), e);
        }
    }

    static String buildHtmlBody(String brandName, String code, int expireMinutes) {
        return """
                <div style="font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,'Helvetica Neue',Arial,sans-serif;max-width:520px;margin:0 auto;padding:28px 24px;color:#18181b;background:#ffffff;border:1px solid #e4e4e7;border-radius:14px;">
                  <h2 style="margin:0 0 12px;font-size:20px;font-weight:600;color:#09090b;">%s 邮箱注册验证</h2>
                  <p style="margin:0 0 18px;font-size:14px;line-height:1.6;color:#52525b;">你正在注册 %s 账号，请使用下方 6 位验证码完成邮箱绑定：</p>
                  <div style="margin:0 0 18px;padding:16px 20px;text-align:center;font-size:30px;font-weight:700;letter-spacing:8px;color:#09090b;background:#f4f4f5;border-radius:10px;font-family:ui-monospace,SFMono-Regular,Menlo,Monaco,Consolas,monospace;">%s</div>
                  <p style="margin:0 0 8px;font-size:13px;line-height:1.6;color:#71717a;">验证码有效期 <strong>%d 分钟</strong>，且仅限本次注册使用，请勿向他人泄露。</p>
                  <p style="margin:0;font-size:12px;line-height:1.6;color:#a1a1aa;">如非本人操作，请忽略此邮件。</p>
                </div>
                """.formatted(brandName, brandName, code, expireMinutes);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 1) {
            return "***" + (at >= 0 ? email.substring(at) : "");
        }
        int keep = Math.min(2, at);
        return email.substring(0, keep) + "***" + email.substring(at);
    }
}
