package org.leon.usermodule.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 用户头像本地持久化存储：魔数校验（PNG/JPEG/WEBP/GIF）、大小限制（5MB）、安全文件名防路径穿越。
 */
@Component
public class UserAvatarStorage {

    public static final long MAX_AVATAR_BYTES = 5L * 1024 * 1024;
    private static final Pattern SAFE_FILENAME = Pattern.compile("^[0-9]+_[a-f0-9]{16}\\.(png|jpg|webp|gif)$");

    public record AvatarResource(byte[] bytes, String contentType) {
    }

    private final Path baseDir;

    public UserAvatarStorage(
            @Value("${user.avatar-dir:${user.home}/.ez-up/avatars}") String avatarDir) {
        this.baseDir = Paths.get(avatarDir).toAbsolutePath().normalize();
    }

    public String save(Long userId, MultipartFile file) {
        if (userId == null) {
            throw new IllegalArgumentException("用户身份无效");
        }
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请选择要上传的头像图片");
        }
        if (file.getSize() > MAX_AVATAR_BYTES) {
            throw new IllegalArgumentException("头像图片不能超过 5MB");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new IllegalStateException("读取上传图片失败", e);
        }
        if (bytes.length > MAX_AVATAR_BYTES) {
            throw new IllegalArgumentException("头像图片不能超过 5MB");
        }
        String ext = detectImageExt(bytes);
        if (ext == null) {
            throw new IllegalArgumentException("仅支持 PNG、JPG、WEBP 或 GIF 格式图片");
        }
        String token = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        String filename = userId + "_" + token + "." + ext;
        try {
            Files.createDirectories(baseDir);
            Path target = baseDir.resolve(filename).normalize();
            if (!target.startsWith(baseDir)) {
                throw new IllegalArgumentException("非法文件名");
            }
            Files.write(target, bytes);
            return filename;
        } catch (IOException e) {
            throw new IllegalStateException("保存头像文件失败", e);
        }
    }

    public AvatarResource load(String filename) {
        if (filename == null || !SAFE_FILENAME.matcher(filename).matches()) {
            return null;
        }
        Path target = baseDir.resolve(filename).normalize();
        if (!target.startsWith(baseDir) || !Files.isRegularFile(target)) {
            return null;
        }
        try {
            byte[] bytes = Files.readAllBytes(target);
            return new AvatarResource(bytes, contentTypeFor(filename));
        } catch (IOException e) {
            return null;
        }
    }

    private static String detectImageExt(byte[] data) {
        if (data == null || data.length < 12) {
            return null;
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if ((data[0] & 0xFF) == 0x89 && data[1] == 0x50 && data[2] == 0x4E && data[3] == 0x47) {
            return "png";
        }
        // JPEG: FF D8 FF
        if ((data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        // GIF: GIF87a / GIF89a
        if (data[0] == 'G' && data[1] == 'I' && data[2] == 'F' && data[3] == '8') {
            return "gif";
        }
        // WEBP: RIFF....WEBP
        if (data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
                && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P') {
            return "webp";
        }
        return null;
    }

    private static String contentTypeFor(String filename) {
        if (filename.endsWith(".png")) return "image/png";
        if (filename.endsWith(".jpg")) return "image/jpeg";
        if (filename.endsWith(".webp")) return "image/webp";
        if (filename.endsWith(".gif")) return "image/gif";
        return "application/octet-stream";
    }
}
