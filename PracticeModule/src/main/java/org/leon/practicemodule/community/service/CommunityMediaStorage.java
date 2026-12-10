package org.leon.practicemodule.community.service;

import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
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
 * 圈子朋友圈配图本地持久化存储：魔数校验（PNG/JPG/WEBP/GIF）、大小限制（5MB）、安全文件名防路径穿越。
 */
@Component
public class CommunityMediaStorage {

    public static final long MAX_IMAGE_BYTES = 5L * 1024 * 1024;
    private static final Pattern SAFE_FILENAME = Pattern.compile("^[0-9]+_[a-f0-9]{16}\\.(png|jpg|webp|gif)$");

    public record MediaResource(byte[] bytes, String contentType) {
    }

    private final Path baseDir;

    public CommunityMediaStorage(
            @Value("${community.media-dir:${user.home}/.ez-up/community-media}") String mediaDir) {
        this.baseDir = Paths.get(mediaDir).toAbsolutePath().normalize();
    }

    public String save(Long userId, MultipartFile file) {
        if (userId == null) {
            throw new PracticeException(PracticeErrorCode.IDENTITY_MISSING, "用户身份无效");
        }
        if (file == null || file.isEmpty()) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "请选择要上传的图片");
        }
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "单张图片不能超过 5MB");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "读取上传图片失败");
        }
        if (bytes.length > MAX_IMAGE_BYTES) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "单张图片不能超过 5MB");
        }
        String ext = detectImageExt(bytes);
        if (ext == null) {
            throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "仅支持 PNG、JPG、WEBP 或 GIF 格式图片");
        }
        String token = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        String filename = userId + "_" + token + "." + ext;
        try {
            Files.createDirectories(baseDir);
            Path target = baseDir.resolve(filename).normalize();
            if (!target.startsWith(baseDir)) {
                throw new PracticeException(PracticeErrorCode.BAD_REQUEST, "非法文件名");
            }
            Files.write(target, bytes);
            return filename;
        } catch (IOException e) {
            throw new IllegalStateException("保存圈子图片失败", e);
        }
    }

    public MediaResource load(String filename) {
        if (filename == null || !SAFE_FILENAME.matcher(filename).matches()) {
            return null;
        }
        Path target = baseDir.resolve(filename).normalize();
        if (!target.startsWith(baseDir) || !Files.isRegularFile(target)) {
            return null;
        }
        try {
            return new MediaResource(Files.readAllBytes(target), contentTypeFor(filename));
        } catch (IOException e) {
            return null;
        }
    }

    private static String detectImageExt(byte[] data) {
        if (data == null || data.length < 12) return null;
        if ((data[0] & 0xFF) == 0x89 && data[1] == 0x50 && data[2] == 0x4E && data[3] == 0x47) return "png";
        if ((data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF) return "jpg";
        if (data[0] == 'G' && data[1] == 'I' && data[2] == 'F' && data[3] == '8') return "gif";
        if (data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
                && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P') return "webp";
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
