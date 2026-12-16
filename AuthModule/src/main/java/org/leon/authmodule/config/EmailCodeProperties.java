package org.leon.authmodule.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 163 邮箱注册验证码发送与频控配置。
 * 发件账号与授权码走 Spring Mail 标准配置（spring.mail.username / spring.mail.password），
 * 本地未配授权码时可把 auth.mail.mock 设为 true 改打服务端日志调试。
 */
@Data
@Component
@ConfigurationProperties(prefix = "auth.mail")
public class EmailCodeProperties {

    /** true = 本地 mock 模式：不连接 163 SMTP，在服务端日志输出验证码 */
    private boolean mock = false;

    /** 邮件发件人显示名称（邮件头 From 邮箱地址仍严格使用 spring.mail.username） */
    private String fromName = "EZ-Up";

    /** 验证码有效时长（秒），默认 5 分钟 */
    private int codeTtlSeconds = 300;

    /** 同邮箱重发冷却（秒），默认 60 秒 */
    private int cooldownSeconds = 60;

    /** 单邮箱单日最多发送次数 */
    private int dailyLimitPerEmail = 10;

    /** 单 IP 每小时最多发送次数 */
    private int hourlyLimitPerIp = 20;

    /** 单枚验证码最多允许连续输错次数，超过立即作废 */
    private int maxVerifyFailures = 5;
}
