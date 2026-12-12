package org.leon.practicemodule.oj.sandbox;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 语言白名单测试：当前仅开放 Python 3 与 C 语言，Java / C++ 均已下线拒绝。
 */
class JudgeLanguageTest {

    @Test
    @DisplayName("空语言按 Python 3 处理，支持 python3/python 与 c 大小写不敏感")
    void ofNormalizes() {
        assertEquals(JudgeLanguage.PYTHON, JudgeLanguage.of(null));
        assertEquals(JudgeLanguage.PYTHON, JudgeLanguage.of("  "));
        assertEquals(JudgeLanguage.PYTHON, JudgeLanguage.of("Python3"));
        assertEquals(JudgeLanguage.PYTHON, JudgeLanguage.of("python"));
        assertEquals(JudgeLanguage.C, JudgeLanguage.of("c"));
        assertEquals(JudgeLanguage.C, JudgeLanguage.of("C"));
    }

    @Test
    @DisplayName("Java / C++ 及其他未开放语言必须报错拒绝")
    void ofRejectsRemovedAndUnknownLanguages() {
        assertThrows(IllegalArgumentException.class, () -> JudgeLanguage.of("java"));
        assertThrows(IllegalArgumentException.class, () -> JudgeLanguage.of("JAVA"));
        assertThrows(IllegalArgumentException.class, () -> JudgeLanguage.of("cpp"));
        assertThrows(IllegalArgumentException.class, () -> JudgeLanguage.of("c++"));
        assertThrows(IllegalArgumentException.class, () -> JudgeLanguage.of("rust"));
    }

    @Test
    @DisplayName("编译与运行命令符合 Python 3 与 C11 (GCC) 沙箱规范")
    void commandsMatchPythonAndC() {
        assertEquals("python3 main.py", JudgeLanguage.PYTHON.runCommand(256));
        assertEquals("main.py", JudgeLanguage.PYTHON.sourceFile());
        assertEquals("./main", JudgeLanguage.C.runCommand(256));
        assertEquals("main.c", JudgeLanguage.C.sourceFile());
        assertTrue(JudgeLanguage.C.compileCommand().contains("gcc"));
        assertTrue(JudgeLanguage.C.compileCommand().contains("-std=c11"));
    }

    @Test
    @DisplayName("默认仅开放 Python 3 演示时，其他语言统一返回内存吃紧提示")
    void requireAllowedPythonOnlyReturnsMemoryTightMessage() {
        Set<JudgeLanguage> pythonOnly = JudgeLanguage.parseAllowed("python3");
        assertEquals(Set.of(JudgeLanguage.PYTHON), pythonOnly);
        assertEquals(JudgeLanguage.PYTHON, JudgeLanguage.requireAllowed(null, pythonOnly));
        assertEquals(JudgeLanguage.PYTHON, JudgeLanguage.requireAllowed("python3", pythonOnly));
        assertEquals(JudgeLanguage.PYTHON, JudgeLanguage.requireAllowed("python", pythonOnly));

        for (String other : new String[]{"c", "C", "java", "cpp", "c++", "javascript", "go"}) {
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                    () -> JudgeLanguage.requireAllowed(other, pythonOnly));
            assertEquals(JudgeLanguage.PYTHON_ONLY_MESSAGE, ex.getMessage());
        }
    }

    @Test
    @DisplayName("显式放开 python3,c 时，C 语言可正常通过白名单")
    void requireAllowedSupportsEnablingC() {
        Set<JudgeLanguage> allowed = JudgeLanguage.parseAllowed("python3,c");
        assertEquals(JudgeLanguage.C, JudgeLanguage.requireAllowed("c", allowed));
        assertEquals(JudgeLanguage.PYTHON, JudgeLanguage.requireAllowed("python3", allowed));
    }
}
