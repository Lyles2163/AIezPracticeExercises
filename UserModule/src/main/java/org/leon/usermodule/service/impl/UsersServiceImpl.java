package org.leon.usermodule.service.impl;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import org.leon.usermodule.cache.CacheKeys;
import org.leon.usermodule.cache.ProfileCache;
import org.leon.usermodule.feign.AuthModuleClient;
import org.leon.usermodule.mapper.UserProfileExtMapper;
import org.leon.usermodule.mapper.UserProfileRow;
import org.leon.usermodule.pojo.InternalEmailCodeVerifyReq;
import org.leon.usermodule.pojo.InternalEmailCodeVerifyResp;
import org.leon.usermodule.pojo.UserEmailBindReq;
import org.leon.usermodule.pojo.Users;
import org.leon.usermodule.pojo.UserProfileUpdateReq;
import org.leon.usermodule.pojo.vo.UserMeVO;
import org.leon.usermodule.service.UserAvatarStorage;
import org.leon.usermodule.service.UsersService;
import org.leon.usermodule.mapper.UsersMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
* @author Administrator
* @description 针对表【users_dev(用户核心账号表)】的数据库操作Service实现
* @createDate 2026-09-10 15:29:46
*/
@Service
public class UsersServiceImpl extends ServiceImpl<UsersMapper, Users>
    implements UsersService {
    private static final Pattern CN_MOBILE = Pattern.compile("^1[3-9]\\d{9}$");
    private static final int MAX_EMAIL_LENGTH = 128;
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[a-z0-9](?:[a-z0-9._%+-]{0,62}[a-z0-9])?@[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+$");
    private static final Pattern EMAIL_CODE_PATTERN = Pattern.compile("^\\d{6}$");

    @Autowired
    private UsersMapper usersMapper;

    @Autowired
    private UserProfileExtMapper userProfileExtMapper;

    @Autowired
    private UserAvatarStorage userAvatarStorage;

    @Autowired(required = false)
    private AuthModuleClient authModuleClient;

    /** 可选注入：单测构造的服务没有缓存 bean，行为退化为原样查库 */
    @Autowired(required = false)
    private ProfileCache profileCache;

    private String profileKey(Long userId, String username) {
        return userId != null ? CacheKeys.profile(userId) : CacheKeys.profile(username);
    }

    private void invalidateProfile(UserProfileRow row) {
        if (profileCache == null || row == null) {
            return;
        }
        profileCache.evict(CacheKeys.profile(row.getUserId()));
        if (row.getUsername() != null) {
            profileCache.evict(CacheKeys.profile(row.getUsername()));
        }
    }

    @Override
    public List<Users> selectAll() {
        return usersMapper.selectList(null);
    }

    @Override
    public void deleteById(Integer id) {
        usersMapper.deleteById(id);
        if (profileCache != null && id != null) {
            profileCache.evict(CacheKeys.profile(id.longValue()));
        }
    }

    @Override
    public List<Users> getUserInfo(Integer userId) {
        return usersMapper.getUserInfo(userId);
    }

    @Override
    public UserMeVO getProfile(Long userId, String username) {
        String key = profileCache == null || (userId == null && username == null)
                ? null : profileKey(userId, username);
        if (key != null) {
            UserMeVO cached = profileCache.get(key, UserMeVO.class);
            if (cached != null) {
                return cached;
            }
        }
        UserProfileRow row = findProfileRow(userId, username);
        if (row == null) {
            return null;
        }
        UserMeVO vo = toVo(row);
        if (key != null) {
            profileCache.set(key, vo, CacheKeys.PROFILE_TTL);
        }
        return vo;
    }

    @Override
    public UserMeVO updateProfile(Long userId, String username, UserProfileUpdateReq req) {
        UserProfileRow current = findProfileRow(userId, username);
        if (current == null) {
            throw new IllegalArgumentException("用户身份不存在，请重新登录");
        }
        if (req == null) {
            throw new IllegalArgumentException("请提供要修改的个人资料");
        }
        String nickname = normalizeText(req.getNickname(), 32, "昵称最多 32 个字符");
        String bio = normalizeText(req.getBio(), 160, "个人简介最多 160 个字符");
        String school = normalizeText(req.getSchool(), 64, "学校/组织名称最多 64 个字符");
        String major = normalizeText(req.getMajor(), 64, "专业/方向名称最多 64 个字符");

        String phone = req.getPhone() == null ? null : req.getPhone().trim();
        if (StringUtils.hasText(phone)) {
            if (!CN_MOBILE.matcher(phone).matches()) {
                throw new IllegalArgumentException("手机号格式不正确，请输入 11 位中国大陆手机号");
            }
            if (usersMapper.countPhoneOwnedByOther(phone, current.getUserId()) > 0) {
                throw new IllegalArgumentException("该手机号已被其他账号绑定");
            }
            usersMapper.updatePhone(current.getUserId(), phone);
        }

        userProfileExtMapper.upsertProfileExt(current.getUserId(), nickname, bio, school, major);
        UserProfileRow refreshed = findProfileRow(current.getUserId(), current.getUsername());
        invalidateProfile(current);
        return refreshed == null ? toVo(current) : toVo(refreshed);
    }

    @Override
    public UserMeVO bindEmail(Long userId, String username, UserEmailBindReq req) {
        UserProfileRow current = findProfileRow(userId, username);
        if (current == null) {
            throw new IllegalArgumentException("用户身份不存在，请重新登录");
        }
        if (req == null) {
            throw new IllegalArgumentException("请提供要绑定的邮箱与验证码");
        }
        String email = req.getEmail() == null ? "" : req.getEmail().trim().toLowerCase(Locale.ROOT);
        if (email.isEmpty() || email.length() > MAX_EMAIL_LENGTH || email.contains("..")
                || !EMAIL_PATTERN.matcher(email).matches()) {
            throw new IllegalArgumentException("请输入有效的邮箱地址");
        }
        String emailCode = req.getEmailCode() == null ? "" : req.getEmailCode().trim();
        if (!EMAIL_CODE_PATTERN.matcher(emailCode).matches()) {
            throw new IllegalArgumentException("请输入 6 位邮箱验证码");
        }
        if (usersMapper.countEmailOwnedByOther(email, current.getUserId()) > 0) {
            throw new IllegalArgumentException("该邮箱已被其他账号绑定");
        }
        if (authModuleClient == null) {
            throw new IllegalArgumentException("邮箱验证码校验服务暂不可用，请稍后重试");
        }
        InternalEmailCodeVerifyResp verifyResp;
        try {
            verifyResp = authModuleClient.verifyAndConsumeEmailCode(
                    new InternalEmailCodeVerifyReq(email, emailCode));
        } catch (Exception e) {
            throw new IllegalArgumentException("邮箱验证码校验服务暂不可用，请稍后重试");
        }
        if (verifyResp == null || !verifyResp.isOk()) {
            String msg = (verifyResp != null && StringUtils.hasText(verifyResp.getMessage()))
                    ? verifyResp.getMessage()
                    : "邮箱验证码错误或已过期";
            throw new IllegalArgumentException(msg);
        }
        try {
            int affected = usersMapper.updateEmail(current.getUserId(), email);
            if (affected <= 0) {
                throw new IllegalArgumentException("邮箱写入数据库失败，请稍后重试");
            }
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("该邮箱已被其他账号绑定");
        }
        UserProfileRow refreshed = findProfileRow(current.getUserId(), current.getUsername());
        if (refreshed == null || !email.equalsIgnoreCase(refreshed.getEmail())) {
            throw new IllegalArgumentException("邮箱写入校验失败，请刷新后重试");
        }
        invalidateProfile(refreshed);
        return toVo(refreshed);
    }

    @Override
    public String updateAvatar(Long userId, String username, MultipartFile file) {
        UserProfileRow current = findProfileRow(userId, username);
        if (current == null) {
            throw new IllegalArgumentException("用户身份不存在，请重新登录");
        }
        String filename = userAvatarStorage.save(current.getUserId(), file);
        String avatarUrl = "/user/avatar/" + filename;
        userProfileExtMapper.upsertAvatarUrl(current.getUserId(), avatarUrl);
        invalidateProfile(current);
        return avatarUrl;
    }

    private UserProfileRow findProfileRow(Long userId, String username) {
        UserProfileRow row = null;
        if (userId != null) {
            row = usersMapper.selectProfileById(userId);
        }
        if (row == null && StringUtils.hasText(username)) {
            row = usersMapper.selectProfileByUsername(username.trim());
        }
        return row;
    }

    private static String normalizeText(String raw, int maxLen, String errMsg) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > maxLen) {
            throw new IllegalArgumentException(errMsg);
        }
        return trimmed;
    }

    private static UserMeVO toVo(UserProfileRow row) {
        return new UserMeVO(
                row.getUserId(),
                row.getUsername(),
                row.getRoleId(),
                row.getStatus(),
                row.getPhone(),
                row.getEmail(),
                row.getCreatedAt() == null ? null : row.getCreatedAt().getTime(),
                row.getLastLoginAt() == null ? null : row.getLastLoginAt().getTime(),
                row.getLastLoginIp(),
                row.getNickname(),
                row.getBio(),
                row.getSchool(),
                row.getMajor(),
                row.getAvatarUrl()
        );
    }
}




