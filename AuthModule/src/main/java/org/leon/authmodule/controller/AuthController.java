package org.leon.authmodule.controller;

import io.jsonwebtoken.Claims;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.leon.authmodule.pojo.LoginRequest;
import org.leon.authmodule.pojo.RegisterRequest;
import org.leon.authmodule.pojo.ResetPasswordRequest;
import org.leon.authmodule.pojo.Result;
import org.leon.authmodule.pojo.SendEmailCodeRequest;
import org.leon.authmodule.service.AuthService;
import org.leon.authmodule.service.CaptchaService;
import org.leon.authmodule.service.EmailCodeService;
import org.leon.authmodule.service.RegisteredUserCountService;
import org.leon.authmodule.service.TurnstileVerifyService;
import org.leon.authmodule.util.IpUtil;
import org.leon.commonjwt.config.JwtConfig;
import org.leon.commonjwt.utils.JwtUtil;
import org.leon.loggingmodule.annotation.LogBiz;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.Map;
@Slf4j
@RestController
@RequestMapping("/auth")
public class AuthController {
    @Autowired
    private JwtUtil jwtUtil; // 自动注入 CommonJwt 模块的工具类
    
    @Autowired
    private AuthService AuthService;
    
    

    @Autowired
    private CaptchaService captchaService;

    @Autowired
    private EmailCodeService emailCodeService;

    @Autowired
    private RegisteredUserCountService registeredUserCountService;

    @Autowired(required = false)
    private TurnstileVerifyService turnstileVerifyService;

    /**
     * 取一张图形验证码。答案只存 Redis，响应里不含明文。
     */
    @GetMapping("/captcha")
    public Result captcha() {
        return Result.success(captchaService.generate());
    }

    /**
     * 查询累计注册用户总数（Redis 缓存 + 数据库兜底，供首页 CountUp 展示）。
     */
    @GetMapping("/user-count")
    public Result userCount() {
        return Result.success(Map.of("count", registeredUserCountService.getRegisteredUserCount()));
    }

    @Resource
    private JwtConfig jwtConfig;

    @Autowired(required = false)
    private Environment environment;

    private void rejectInProd() {
        if (environment != null && environment.acceptsProfiles(Profiles.of("prod"))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Not Found");
        }
    }

    @GetMapping("/testLogin")
    public String testLogin() {
        rejectInProd();
        // 1. 模拟一个用户登录成功，拿到用户ID和用户名
        Long userId = 1001L;
        String username = "testUser";

        // 2. 将用户信息放入 Map，作为 JWT 的载荷 (Payload)
        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", userId);
        claims.put("username", username);
        // 3. 调用 CommonJwt 模块的工具类生成 Token
        String token = jwtUtil.generateToken(userId, username); // 使用你写的默认方法
        // 如果你想把 Map 传进去，也可以用：jwtUtil.generateToken(claims);

        return "登录成功！你的 Token 是：\n" + token;
    }
    @GetMapping("/testLogin2")
    public String testLogin2() {
        rejectInProd();
        // 1. 模拟一个用户登录成功，拿到用户ID和用户名
        Long userId = 1001L;
        String username = "testUser";
        String userRole =  "ADMIN";

        // 2. 将用户信息放入 Map，作为 JWT 的载荷 (Payload)
        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", userId);
        claims.put("username", username);
        claims.put("userRole", userRole);

        // 3. 调用 CommonJwt 模块的工具类生成 Token
        String token2 = jwtUtil.generateToken2(userId, username,userRole); // JWT
        // 如果你想把 Map 传进去，也可以用：jwtUtil.generateToken(claims);

        return "登录成功！你的 Token 是：\n" + token2;
    }
    @GetMapping("testGetClaimsFromToke")
    public Claims testGetClaimsFromToke(){
        rejectInProd();
        // 1. 模拟一个用户登录成功，拿到用户ID和用户名
        Long userId = 1001L;
        String username = "testUser";
        String userRole =  "ADMIN";

        // 2. 将用户信息放入 Map，作为 JWT 的载荷 (Payload)
        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", userId);
        claims.put("username", username);
        claims.put("userRole", userRole);

        // 3. 调用 CommonJwt 模块的工具类生成 Token
        String token2 = jwtUtil.generateToken2(userId, username,userRole); // JWT
        // 如果你想把 Map 传进去，也可以用：jwtUtil.generateToken(claims);

        Claims result=jwtUtil.getClaimsFromToken(token2);
        return  result;
    }

    private Result verifyTurnstileIfEnabled(String turnstileToken, String expectedAction, HttpServletRequest servletRequest) {
        if (turnstileVerifyService == null) {
            return null;
        }
        String clientIp = servletRequest == null ? null : IpUtil.getClientIp(servletRequest);
        TurnstileVerifyService.VerifyResult check = turnstileVerifyService.verify(turnstileToken, expectedAction, clientIp);
        return check.passed() ? null : Result.error(check.errorMessage());
    }

    @LogBiz(value = "用户登录", type = "AUTH_LOGIN")
    @PostMapping("/login")
    public Result login(@RequestBody LoginRequest request,
                        @RequestHeader(value = TurnstileVerifyService.HEADER_NAME, required = false) String turnstileToken,
                        HttpServletRequest servletRequest) {
        Result turnstileError = verifyTurnstileIfEnabled(turnstileToken, TurnstileVerifyService.ACTION_LOGIN, servletRequest);
        if (turnstileError != null) {
            return turnstileError;
        }
        return AuthService.login(request, IpUtil.getClientIp(servletRequest));
    }

    private String resolveToken(String header){
        if (header==null||!header.startsWith(("Bearer"))) return null;
        return header.substring((7));
    }

    @LogBiz(value = "用户登出", type = "AUTH_LOGOUT")
    @PostMapping("/logout")
    public  Result logout(@RequestHeader(value = "Authorization",required = false) String authorization){

        String token =resolveToken(authorization);
        return AuthService.logout(token);
    }


    @LogBiz(value = "发送注册邮箱验证码", type = "AUTH_EMAIL_CODE")
    @PostMapping(value = "/email/send-code", produces = "application/json")
    public Result sendEmailCode(@RequestBody(required = false) SendEmailCodeRequest request,
                                HttpServletRequest servletRequest) {
        String email = request == null ? null : request.getEmail();
        return emailCodeService.sendRegisterCode(email, IpUtil.getClientIp(servletRequest));
    }

    @LogBiz(value = "用户注册", type = "AUTH_REGISTER")
    @PostMapping("/register")
    public Result register(@RequestBody RegisterRequest request,
                           @RequestHeader(value = TurnstileVerifyService.HEADER_NAME, required = false) String turnstileToken,
                           HttpServletRequest servletRequest) {
        Result turnstileError = verifyTurnstileIfEnabled(turnstileToken, TurnstileVerifyService.ACTION_REGISTER, servletRequest);
        if (turnstileError != null) {
            return turnstileError;
        }
        return AuthService.register(request);
    }

    @LogBiz(value = "发送重置密码邮箱验证码", type = "AUTH_PASSWORD_RESET_CODE")
    @PostMapping(value = "/password/send-code", produces = "application/json")
    public Result sendResetPasswordEmailCode(@RequestBody(required = false) SendEmailCodeRequest request,
                                             HttpServletRequest servletRequest) {
        String email = request == null ? null : request.getEmail();
        return emailCodeService.sendPasswordResetCode(email, IpUtil.getClientIp(servletRequest));
    }

    @LogBiz(value = "邮箱验证码重置密码", type = "AUTH_PASSWORD_RESET")
    @PostMapping(value = "/password/reset", produces = "application/json")
    public Result resetPassword(@RequestBody(required = false) ResetPasswordRequest request,
                                @RequestHeader(value = TurnstileVerifyService.HEADER_NAME, required = false) String turnstileToken,
                                HttpServletRequest servletRequest) {
        Result turnstileError = verifyTurnstileIfEnabled(turnstileToken, TurnstileVerifyService.ACTION_PASSWORD_RESET, servletRequest);
        if (turnstileError != null) {
            return turnstileError;
        }
        return AuthService.resetPasswordByEmail(request);
    }






}