package org.leon.usermodule.feign;

import org.leon.usermodule.pojo.InternalEmailCodeVerifyReq;
import org.leon.usermodule.pojo.InternalEmailCodeVerifyResp;
import org.leon.usermodule.pojo.vo.UserProfileVO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "AuthModuleServer", path = "/auth/internal")
public interface AuthModuleClient {

    /** 用户不存在时抛 FeignException(status=404)，消费端据此走"不重试"分支。 */
    @GetMapping("/users/{userId}")
    UserProfileVO getUserProfile(@PathVariable("userId") Long userId);

    /** 校验并原子消费指定邮箱的 6 位验证码（用于存量用户补绑邮箱）。 */
    @PostMapping("/email-code/verify-consume")
    InternalEmailCodeVerifyResp verifyAndConsumeEmailCode(@RequestBody InternalEmailCodeVerifyReq req);
}
