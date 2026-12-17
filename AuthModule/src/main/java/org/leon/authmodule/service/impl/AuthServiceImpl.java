package org.leon.authmodule.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import io.jsonwebtoken.Claims;
import lombok.extern.slf4j.Slf4j;
import org.leon.authmodule.mapper.AuthMapper;
import org.leon.authmodule.mq.LoginEventPublisher;
import org.leon.authmodule.pojo.LoginRequest;
import org.leon.authmodule.pojo.RegisterRequest;
import org.leon.authmodule.pojo.ResetPasswordRequest;
import org.leon.authmodule.pojo.Result;
import org.leon.authmodule.pojo.Users;
import org.leon.authmodule.pojo.mq.LoginSuccessEvent;
import org.leon.authmodule.service.AuthRedisService;
import org.leon.authmodule.service.AuthService;
import org.leon.authmodule.service.CaptchaService;
import org.leon.authmodule.service.EmailCodeService;
import org.leon.authmodule.service.RegisteredUserCountService;
import org.leon.authmodule.util.TokenFingerprint;
import org.leon.commonjwt.utils.JwtUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

@Slf4j
@Service
public class AuthServiceImpl extends ServiceImpl<AuthMapper, Users>
        implements AuthService {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-zA-Z0-9_]{4,20}$");
    private static final Pattern EMAIL_CODE_PATTERN = Pattern.compile("^\\d{6}$");
    private static final int PASSWORD_MIN = 8;
    private static final int PASSWORD_MAX = 64;

    @Autowired
    private AuthMapper AuthMapper;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private AuthRedisService authRedisService;

    @Autowired
    private CaptchaService captchaService;

    @Autowired
    private EmailCodeService emailCodeService;

    @Autowired
    private LoginEventPublisher loginEventPublisher;

    @Autowired(required = false)
    private RegisteredUserCountService registeredUserCountService;

    /** 直接读配置，避免依赖 JwtConfig 的具体 API */
    @Value("${leon.jwt.expiration:7200000}")
    private long jwtExpiration;

    private final PasswordEncoder passwordEncoder;

    public AuthServiceImpl(PasswordEncoder passwordEncoder) {
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public Result register(RegisterRequest request) {
        if (request == null) {
            return Result.error("请填写注册信息");
        }

        String username = request.getUsername() == null ? "" : request.getUsername().trim();
        String password = request.getPassword();
        if (!USERNAME_PATTERN.matcher(username).matches()) {
            return Result.error("用户名需为 4-20 位字母、数字或下划线");
        }
        if (password == null || password.length() < PASSWORD_MIN || password.length() > PASSWORD_MAX) {
            return Result.error("密码长度需为 8-64 位");
        }

        String email = emailCodeService.normalizeEmail(request.getEmail());
        if (!emailCodeService.isValidEmail(email)) {
            return Result.error("请输入有效的邮箱地址");
        }

        String emailCode = request.getEmailCode() == null ? "" : request.getEmailCode().trim();
        if (!EMAIL_CODE_PATTERN.matcher(emailCode).matches()) {
            return Result.error("请输入 6 位数字邮箱验证码");
        }

        EmailCodeService.VerifyResult verifyResult = emailCodeService.verifyCode(email, emailCode);
        if (verifyResult == EmailCodeService.VerifyResult.TOO_MANY_ATTEMPTS) {
            return Result.error("邮箱验证码错误次数过多，请重新获取");
        }
        if (verifyResult != EmailCodeService.VerifyResult.OK) {
            return Result.error("邮箱验证码错误或已过期");
        }

        // 先验重再消费验证码：避免用户因重名修改用户名时，还要重新等待发一封邮件
        if (AuthMapper.selectByUsername(username) != null) {
            log.info("[注册] 用户名冲突 username={}", username);
            return Result.error("用户名已存在");
        }
        if (AuthMapper.countByEmail(email) > 0) {
            log.info("[注册] 邮箱冲突 username={} email={}", username, email);
            return Result.error("该邮箱已注册");
        }

        if (!emailCodeService.consumeCode(email, emailCode)) {
            return Result.error("邮箱验证码错误或已过期");
        }

        String encodedPassword = passwordEncoder.encode(password);
        String phone = request.getPhone() == null || request.getPhone().isBlank() ? null : request.getPhone().trim();
        try {
            AuthMapper.register(username, encodedPassword, phone, email);
        } catch (DuplicateKeyException e) {
            // users_dev 上有三个唯一索引：uk_users_username、uk_users_dev_email、uk_users_dev_phone
            String violated = e.getMostSpecificCause().getMessage();
            if (violated != null && violated.contains("uk_users_username")) {
                log.info("[注册] 用户名冲突 username={}", username);
                return Result.error("用户名已存在");
            }
            if (violated != null && violated.contains("uk_users_dev_email")) {
                log.info("[注册] 邮箱冲突 username={} email={}", username, email);
                return Result.error("该邮箱已注册");
            }
            if (violated != null && violated.contains("uk_users_dev_phone")) {
                log.info("[注册] 手机号冲突 username={} phone={}", username, phone);
                return Result.error("该手机号已注册");
            }
            log.info("[注册] 唯一键冲突 username={}", username);
            return Result.error("账号信息已存在，请更换用户名或邮箱");
        }
        if (registeredUserCountService != null) {
            registeredUserCountService.evictCache();
        }
        return Result.success("注册成功");
    }

    @Override
    public Result login(LoginRequest request, String clientIp) {
        // 图形码放在最前面：一次登录尝试必须先过人机校验，才轮到查库比对密码。
        // verifyAndConsume 无论成败都会作废这张图，所以撞库者每次都要重新取一张。
        if (!captchaService.verifyAndConsume(request.getCaptchaKey(), request.getCaptchaCode())) {
            return Result.error("图形验证码错误或已失效");
        }

        Users users = AuthMapper.selectByUsername(request.getUsername());
        if (users == null) {
            return Result.error("用户名或密码错误");
        }

        boolean isPassword = passwordEncoder.matches(request.getPassword(), users.getPassword_hash());
        if (!isPassword) {
            return Result.error("密码错误");
        }

        return Result.success(issueLogin(users, clientIp));
    }

    @Override
    public Map<String, Object> issueLogin(Users users, String clientIp) {
        // 1. 记录本次登录信息，失败则不签发 token，避免出现"已登录但无记录"
        AuthMapper.updateLastLogin(users.getId(), clientIp);

        // 2. 生成 JWT
        String token = jwtUtil.generateToken2(users.getId(), users.getUsername(), users.getRoleId());

        // 3. 写入 Redis（token + 用户信息，TTL 与 JWT 一致）
        authRedisService.saveLoginInfo(users.getId(), token, users, jwtExpiration);

        // 5. 发布登录事件。MQ 是"尽力而为"：Broker 不可用绝不能把登录搞挂。
        String traceId = UUID.randomUUID().toString();
        try {
            loginEventPublisher.publish(new LoginSuccessEvent(
                    users.getId(), users.getUsername(), traceId, clientIp,
                    System.currentTimeMillis(), TokenFingerprint.of(token)));
        } catch (Exception e) {
            log.error("[登录事件] 发布失败，登录继续。userId={} traceId={}", users.getId(), traceId, e);
        }

        // 6. 返回给前端
        Map<String, Object> data = new HashMap<>();
        data.put("token", token);
        data.put("userName", users.getUsername());
        Claims claims = jwtUtil.getClaimsFromToken(token);
        data.put("iat", claims.getIssuedAt());
        data.put("exp", claims.getExpiration());
        return data;
    }

    @Override
    public Result logout(String token) {
        //判断redis中是否存在登录用户的token；
        if (token==null || token.isBlank()){
            return  Result.error("未携带token");
        }
        Long userId ;
        try {
            Claims claims=jwtUtil.getClaimsFromToken(token);
            userId =Long.valueOf(claims.getSubject());
        } catch (NumberFormatException e) {
            return Result.success("已退出");
        }
        //只删除当前的这个token的对应的登录信息
        //防止：用户在新设备登录后，旧设备调用logout 将新会话踢掉；
        if (authRedisService.isTokenValid(userId, token)){
            authRedisService.deleteLoginInfo(userId);
        }

        return Result.success("退出成功");
    }

    @Override
    public Result resetPasswordByEmail(ResetPasswordRequest request) {
        if (request == null) {
            return Result.error("请填写重置密码信息");
        }

        String email = emailCodeService.normalizeEmail(request.getEmail());
        if (!emailCodeService.isValidEmail(email)) {
            return Result.error("请输入有效的邮箱地址");
        }

        String emailCode = request.getEmailCode() == null ? "" : request.getEmailCode().trim();
        if (!EMAIL_CODE_PATTERN.matcher(emailCode).matches()) {
            return Result.error("请输入 6 位数字邮箱验证码");
        }

        String newPassword = request.getNewPassword();
        if (newPassword == null || newPassword.length() < PASSWORD_MIN || newPassword.length() > PASSWORD_MAX) {
            return Result.error("新密码长度需为 8-64 位");
        }

        EmailCodeService.VerifyResult verifyResult = emailCodeService.verifyPasswordResetCode(email, emailCode);
        if (verifyResult == EmailCodeService.VerifyResult.TOO_MANY_ATTEMPTS) {
            return Result.error("邮箱验证码错误次数过多，请重新获取");
        }
        if (verifyResult != EmailCodeService.VerifyResult.OK) {
            return Result.error("邮箱验证码错误或已过期");
        }

        Users user = AuthMapper.selectByEmail(email);
        if (user == null) {
            return Result.error("该邮箱未绑定任何账号");
        }
        if (Integer.valueOf(0).equals(user.getStatus()) || Integer.valueOf(3).equals(user.getStatus())) {
            return Result.error("该账号已禁用或注销，无法重置密码");
        }

        if (!emailCodeService.consumePasswordResetCode(email, emailCode)) {
            return Result.error("邮箱验证码错误或已过期");
        }

        String encodedPassword = passwordEncoder.encode(newPassword);
        int affected = AuthMapper.updatePasswordById(user.getId(), encodedPassword);
        if (affected <= 0) {
            return Result.error("密码重置失败，请稍后重试");
        }

        if (authRedisService != null) {
            authRedisService.deleteLoginInfo(user.getId());
        }

        log.info("[忘记密码] 密码重置成功 userId={} username={}", user.getId(), user.getUsername());
        Map<String, Object> payload = new HashMap<>();
        payload.put("username", user.getUsername());
        payload.put("message", "密码重置成功，请使用新密码登录");
        return Result.success(payload);
    }


}