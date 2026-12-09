package org.leon.usermodule.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class UserAvatarStorageTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("接受合法 PNG 图片并落盘后可按安全文件名读回")
    void savesAndLoadsValidPngAvatar() {
        UserAvatarStorage storage = new UserAvatarStorage(tempDir.toString());
        byte[] pngBytes = new byte[]{
                (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
        };
        MockMultipartFile file = new MockMultipartFile("file", "me.png", "image/png", pngBytes);

        String filename = storage.save(10L, file);

        assertTrue(filename.matches("^10_[a-f0-9]{16}\\.png$"));
        var loaded = storage.load(filename);
        assertNotNull(loaded);
        assertEquals("image/png", loaded.contentType());
        assertArrayEquals(pngBytes, loaded.bytes());
    }

    @Test
    @DisplayName("拒绝伪造图片与路径穿越文件名")
    void rejectsInvalidImageAndTraversal() {
        UserAvatarStorage storage = new UserAvatarStorage(tempDir.toString());
        MockMultipartFile bad = new MockMultipartFile("file", "hack.png", "image/png", "not-an-image".getBytes());

        assertThrows(IllegalArgumentException.class, () -> storage.save(10L, bad));
        assertNull(storage.load("../secret.png"));
        assertNull(storage.load("..\\secret.png"));
    }
}
