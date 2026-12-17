package org.leon.authmodule.service;

import com.baomidou.mybatisplus.spring.service.IService;
import org.leon.authmodule.pojo.LoginRequest;
import org.leon.authmodule.pojo.RegisterRequest;
import org.leon.authmodule.pojo.ResetPasswordRequest;
import org.leon.authmodule.pojo.Result;
import org.leon.authmodule.pojo.Users;

import java.util.Map;

/**
* @author Administrator
* @description 针对表【users_dev(用户核心账号表)】的数据库操作Service
* @createDate 2026-09-10 15:29:46
*/
public interface AuthService extends IService<Users> {

    Result register(RegisterRequest request);

    Result login(LoginRequest request, String clientIp);

    /**
     * 给已经通过身份校验的用户落登录态并签发 JWT。
     * 账号密码登录与微信扫码登录共用这一段，保证 Redis 登录态、登录事件、最后登录时间行为一致。
     */
    Map<String, Object> issueLogin(Users users, String clientIp);

    Result logout(String token);

    /** 通过绑定邮箱 + 6 位邮箱验证码重置密码，成功后使旧会话失效 */
    Result resetPasswordByEmail(ResetPasswordRequest request);
}
