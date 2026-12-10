package org.leon.practicemodule.community;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.leon.practicemodule.community.service.CommunityMediaStorage;
import org.leon.practicemodule.exception.PracticeErrorCode;
import org.leon.practicemodule.exception.PracticeException;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class CommunityMediaStorageTest {

    @Test
    @DisplayName("有效 PNG 魔数图片可正常保存与读取，伪造图片与路径穿越被拒绝")
    void saveAndLoad_enforcesMagicBytesAndSafePath(@TempDir Path tempDir) {
        CommunityMediaStorage storage = new CommunityMediaStorage(tempDir.toString());

        byte[] fakePngHeader = new byte[] {
                (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
        };
        MockMultipartFile validPng = new MockMultipartFile("file", "note.png", "image/png", fakePngHeader);

        String savedName = storage.save(42L, validPng);
        assertTrue(savedName.startsWith("42_"));
        assertTrue(savedName.endsWith(".png"));

        CommunityMediaStorage.MediaResource loaded = storage.load(savedName);
        assertNotNull(loaded);
        assertEquals("image/png", loaded.contentType());
        assertArrayEquals(fakePngHeader, loaded.bytes());

        // 伪造文本内容被拒
        MockMultipartFile badFile = new MockMultipartFile(
                "file", "hack.png", "image/png", "not-an-image-at-all".getBytes());
        PracticeException badEx = assertThrows(PracticeException.class, () -> storage.save(42L, badFile));
        assertEquals(PracticeErrorCode.BAD_REQUEST, badEx.errorCode());

        // 路径穿越直接返回 null
        assertNull(storage.load("../secret.png"));
        assertNull(storage.load("..\\secret.png"));
    }
}
