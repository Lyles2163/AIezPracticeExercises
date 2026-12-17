package org.leon.authmodule.service.impl;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.leon.authmodule.config.EmailCodeProperties;
import org.springframework.mail.javamail.JavaMailSender;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class Smtp163EmailSenderTest {

    @Test
    @DisplayName("未配置 163 邮箱账号或授权码时抛出明确配置异常")
    void throwsClearErrorWhenCredentialsMissing() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        EmailCodeProperties props = new EmailCodeProperties();
        Smtp163EmailSender sender = new Smtp163EmailSender(mailSender, props, "", "");

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> sender.sendRegisterCode("user@qq.com", "123456", 5));
        assertTrue(ex.getMessage().contains("MAIL_163_USERNAME"));
    }

    @Test
    @DisplayName("构造标准 163 验证码邮件：From 与发件账号一致，包含标题与 6 位验证码")
    void buildsAndSendsMimeMessageWithMatchingFromAddress() throws Exception {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MimeMessage mimeMessage = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        EmailCodeProperties props = new EmailCodeProperties();
        props.setFromName("EZ-Up");
        Smtp163EmailSender sender = new Smtp163EmailSender(mailSender, props, "sender163@163.com", "auth-code");

        sender.sendRegisterCode("receiver@qq.com", "904218", 5);

        verify(mailSender).send(mimeMessage);
        assertTrue(mimeMessage.getFrom()[0].toString().contains("sender163@163.com"));
        assertEquals("receiver@qq.com", mimeMessage.getAllRecipients()[0].toString());
        assertEquals("【EZ-Up】注册邮箱验证码", mimeMessage.getSubject());
        assertTrue(Smtp163EmailSender.buildHtmlBody("EZ-Up", "904218", 5).contains("904218"));
    }

    @Test
    @DisplayName("构造重置密码验证码邮件：专用标题与正文包含 6 位验证码")
    void buildsAndSendsPasswordResetMimeMessage() throws Exception {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MimeMessage mimeMessage = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        EmailCodeProperties props = new EmailCodeProperties();
        props.setFromName("EZ-Up");
        Smtp163EmailSender sender = new Smtp163EmailSender(mailSender, props, "sender163@163.com", "auth-code");

        sender.sendPasswordResetCode("receiver@qq.com", "531975", 5);

        verify(mailSender).send(mimeMessage);
        assertTrue(mimeMessage.getFrom()[0].toString().contains("sender163@163.com"));
        assertEquals("receiver@qq.com", mimeMessage.getAllRecipients()[0].toString());
        assertEquals("【EZ-Up】重置密码邮箱验证码", mimeMessage.getSubject());
        String html = Smtp163EmailSender.buildPasswordResetHtmlBody("EZ-Up", "531975", 5);
        assertTrue(html.contains("531975"));
        assertTrue(html.contains("重置"));
    }
}
