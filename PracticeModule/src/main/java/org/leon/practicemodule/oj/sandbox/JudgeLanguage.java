package org.leon.practicemodule.oj.sandbox;

import java.util.Locale;

/**
 * 每种语言的判题参数。当前仅开放 Python 3 与 C 语言（已下线 Java / C++）。
 *
 * 两种语言都采用"先编译/语法检查、再运行"：
 * - Python 3 用 {@code py_compile} 做语法检查，语法错误判成 CE；
 * - C 语言用 GCC 13（C11 标准，链接数学库 {@code -lm}）编译成可执行文件后运行。
 */
public enum JudgeLanguage {

    PYTHON("python3", "python:3.11-slim", "main.py",
            "python3 -m py_compile main.py",
            "python3 main.py"),

    C("c", "gcc:13", "main.c",
            "gcc -O2 -std=c11 -o main main.c -lm",
            "./main");

    private final String code;
    private final String image;
    private final String sourceFile;
    private final String compileCommand;
    private final String runCommand;

    JudgeLanguage(String code, String image, String sourceFile,
                  String compileCommand, String runCommand) {
        this.code = code;
        this.image = image;
        this.sourceFile = sourceFile;
        this.compileCommand = compileCommand;
        this.runCommand = runCommand;
    }

    public String code() {
        return code;
    }

    public String image() {
        return image;
    }

    public String sourceFile() {
        return sourceFile;
    }

    public String compileCommand() {
        return compileCommand;
    }

    /** Python 与 C 均靠 docker --memory 限制内存，命令模板保留接口兼容性 */
    public String runCommand(int memoryLimitMb) {
        return runCommand.replace("{mem}", String.valueOf(memoryLimitMb));
    }

    /**
     * 语言白名单解析：空值默认 Python 3；支持 python3/python 与 c；
     * 其他语言（含已下线的 java / cpp）一律抛 IllegalArgumentException，由上层转为 40000。
     */
    public static JudgeLanguage of(String code) {
        if (code == null || code.isBlank()) {
            return PYTHON;
        }
        String normalized = code.trim().toLowerCase(Locale.ROOT);
        if ("python".equals(normalized) || "python3".equals(normalized) || "py".equals(normalized)) {
            return PYTHON;
        }
        if ("c".equals(normalized) || "c11".equals(normalized)) {
            return C;
        }
        throw new IllegalArgumentException("暂不支持的语言：" + code + "（当前仅支持 Python 3 与 C 语言）");
    }
}
