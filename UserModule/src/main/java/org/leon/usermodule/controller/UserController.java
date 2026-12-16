package org.leon.usermodule.controller;

import lombok.extern.slf4j.Slf4j;
import org.leon.loggingmodule.annotation.LogBiz;
import org.leon.usermodule.annotation.LogOperation;
import org.leon.usermodule.pojo.Result;
import org.leon.usermodule.pojo.UserEmailBindReq;
import org.leon.usermodule.pojo.Users;
import org.leon.usermodule.pojo.UserProfileUpdateReq;
import org.leon.usermodule.pojo.vo.UserMeVO;

import org.leon.usermodule.service.UserAvatarStorage;
import org.leon.usermodule.service.UsersService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Slf4j
@RestController
@RequestMapping("/user")
public class UserController {
    private final UsersService usersService;
    private final UserAvatarStorage avatarStorage;

    @Autowired
    public UserController(UsersService usersService, UserAvatarStorage avatarStorage) {
        this.usersService = usersService;
        this.avatarStorage = avatarStorage;
    }

    /** 当前登录用户个人档案（身份仅来自网关注入的 X-User-Id / X-User-Name 头，不接受请求参数） */
    @GetMapping("/profile")
    public Result profile(@RequestHeader(value = "X-User-Id", required = false) Long userId,
                          @RequestHeader(value = "X-User-Name", required = false) String userName) {
        UserMeVO profile = usersService.getProfile(userId, userName);
        if (profile == null) {
            return Result.error("用户身份不存在，请重新登录");
        }
        return Result.success(profile);
    }

    /** 当前登录用户自助修改个人资料（昵称、简介、学校、专业、手机号） */
    @LogBiz(value = "修改个人资料", type = "USER_PROFILE_UPDATE")
    @PutMapping("/profile")
    public Result updateProfile(@RequestHeader(value = "X-User-Id", required = false) Long userId,
                                @RequestHeader(value = "X-User-Name", required = false) String userName,
                                @RequestBody UserProfileUpdateReq req) {
        try {
            UserMeVO updated = usersService.updateProfile(userId, userName, req);
            return Result.success(updated);
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    /** 当前登录用户绑定/更换邮箱（需先调用 /auth/email/send-code 获取 6 位邮箱验证码） */
    @LogBiz(value = "绑定用户邮箱", type = "USER_EMAIL_BIND")
    @PostMapping("/email/bind")
    public Result bindEmail(@RequestHeader(value = "X-User-Id", required = false) Long userId,
                            @RequestHeader(value = "X-User-Name", required = false) String userName,
                            @RequestBody(required = false) UserEmailBindReq req) {
        try {
            UserMeVO updated = usersService.bindEmail(userId, userName, req);
            return Result.success(updated);
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    /** 上传并更新当前用户头像（PNG/JPG/WEBP/GIF，上限 5MB） */
    @LogBiz(value = "上传用户头像", type = "USER_AVATAR_UPLOAD")
    @PostMapping(value = "/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result uploadAvatar(@RequestHeader(value = "X-User-Id", required = false) Long userId,
                               @RequestHeader(value = "X-User-Name", required = false) String userName,
                               @RequestPart("file") MultipartFile file) {
        try {
            String avatarUrl = usersService.updateAvatar(userId, userName, file);
            return Result.success(Map.of("avatarUrl", avatarUrl));
        } catch (IllegalArgumentException e) {
            return Result.error(e.getMessage());
        }
    }

    /** 读取已上传的用户头像二进制（前端经网关携带 JWT 用 requestBlob 拉取） */
    @GetMapping("/avatar/{filename}")
    public ResponseEntity<byte[]> getAvatar(@PathVariable("filename") String filename) {
        UserAvatarStorage.AvatarResource res = avatarStorage.load(filename);
        if (res == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(res.contentType()))
                .cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS).cachePrivate())
                .body(res.bytes());
    }

    @LogOperation
    @GetMapping("/test")
    public String test(){
        return "test success";
    }

    @LogBiz(value = "删除用户", type = "USER_DELETE")
    @DeleteMapping
    public void delete(Integer id){
        usersService.deleteById(id);
    }

    @PostMapping("selectAll")
    public List<Users> selectAll(){
        return usersService.selectAll();
    }
}
