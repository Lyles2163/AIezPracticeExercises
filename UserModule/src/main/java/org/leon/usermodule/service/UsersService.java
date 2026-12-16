package org.leon.usermodule.service;

import org.leon.usermodule.pojo.UserEmailBindReq;
import org.leon.usermodule.pojo.Users;
import org.leon.usermodule.pojo.UserProfileUpdateReq;
import org.leon.usermodule.pojo.vo.UserMeVO;
import com.baomidou.mybatisplus.spring.service.IService;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
* @author Administrator
* @description 针对表【users_dev(用户核心账号表)】的数据库操作Service
* @createDate 2026-09-10 15:29:46
*/
public interface UsersService extends IService<Users> {

    List<Users> selectAll();

    void deleteById(Integer id);

    List<Users> getUserInfo(Integer userId);

    UserMeVO getProfile(Long userId, String username);

    UserMeVO updateProfile(Long userId, String username, UserProfileUpdateReq req);

    UserMeVO bindEmail(Long userId, String username, UserEmailBindReq req);

    String updateAvatar(Long userId, String username, MultipartFile file);
}
