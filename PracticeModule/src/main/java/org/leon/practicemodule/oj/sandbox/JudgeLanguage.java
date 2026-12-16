package org.leon.practicemodule.oj.sandbox;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * 每种语言的判题参数。当前默认仅开放 C 语言演示（服务器内存受限时由 {@code oj.sandbox.allowed-languages} 控制），
 * 保留 Python 3 定义以便日后扩容配置开启。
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

    /** 仅开放 C 语言演示时，前端提交其他语言统一返回的提示文案 */
    public static final String C_ONLY_MESSAGE = "服务器内存吃紧，仅可使用 C 语言演示";
    /** 仅开放 Python 演示时，前端提交其他语言统一返回的提示文案 */
    public static final String PYTHON_ONLY_MESSAGE = "服务器内存吃紧，仅可使用 Python 演示";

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
     * 尝试解析语言编码：空值默认 C 语言；支持 c/c11 与 python3/python/py；
     * 其余语言返回 {@link Optional#empty()}。
     */
    public static Optional<JudgeLanguage> tryOf(String code) {
        if (code == null || code.isBlank()) {
            return Optional.of(C);
        }
        String normalized = code.trim().toLowerCase(Locale.ROOT);
        if ("python".equals(normalized) || "python3".equals(normalized) || "py".equals(normalized)) {
            return Optional.of(PYTHON);
        }
        if ("c".equals(normalized) || "c11".equals(normalized)) {
            return Optional.of(C);
        }
        return Optional.empty();
    }

    /**
     * 语言白名单解析：空值默认 C 语言；支持 c/c11 与 python3/python；
     * 其他语言（含已下线的 java / cpp）一律抛 IllegalArgumentException，由上层转为 40000。
     */
    public static JudgeLanguage of(String code) {
        return tryOf(code).orElseThrow(() ->
                new IllegalArgumentException("暂不支持的语言：" + code + "（当前仅支持 C 语言与 Python 3）"));
    }

    /**
     * 解析允许执行的语言列表（逗号分隔，例如 {@code "c"} 或 {@code "c,python3"}）。
     * 为空时默认仅允许 {@link #C}。
     */
    public static Set<JudgeLanguage> parseAllowed(String csv) {
        if (csv == null || csv.isBlank()) {
            return Collections.unmodifiableSet(EnumSet.of(C));
        }
        EnumSet<JudgeLanguage> allowed = EnumSet.noneOf(JudgeLanguage.class);
        for (String token : csv.split(",")) {
            if (!token.isBlank()) {
                allowed.add(of(token));
            }
        }
        if (allowed.isEmpty()) {
            allowed.add(C);
        }
        return Collections.unmodifiableSet(allowed);
    }

    /**
     * 校验提交语言是否位于当前服务器允许启动容器的语言集合中。
     * 空值自动回落到当前允许集合中的默认语言；当处于单语言演示模式（例如仅含 {@link #C}）时，
     * 提交任何其他语言统一抛出内存吃紧提示，避免启动非允许语言的沙箱容器。
     */
    public static JudgeLanguage requireAllowed(String code, Set<JudgeLanguage> allowed) {
        Set<JudgeLanguage> effective = (allowed == null || allowed.isEmpty())
                ? Set.of(C) : allowed;
        if (code == null || code.isBlank()) {
            return effective.contains(C) ? C : effective.iterator().next();
        }
        Optional<JudgeLanguage> parsed = tryOf(code);
        if (parsed.isPresent() && effective.contains(parsed.get())) {
            return parsed.get();
        }
        if (effective.size() == 1) {
            throw new IllegalArgumentException(singleLanguageMessage(effective.iterator().next()));
        }
        if (parsed.isEmpty()) {
            throw new IllegalArgumentException("暂不支持的语言：" + code);
        }
        throw new IllegalArgumentException("当前服务器未开放该语言：" + code);
    }

    /** 校验已解析的语言是否允许运行容器，不允许时返回统一错误提示。 */
    public static String disallowedMessage(JudgeLanguage language, Set<JudgeLanguage> allowed) {
        Set<JudgeLanguage> effective = (allowed == null || allowed.isEmpty())
                ? Set.of(C) : allowed;
        if (effective.size() == 1) {
            return singleLanguageMessage(effective.iterator().next());
        }
        return "当前服务器未开放该语言：" + (language == null ? "unknown" : language.code());
    }

    private static String singleLanguageMessage(JudgeLanguage only) {
        return only == C ? C_ONLY_MESSAGE : PYTHON_ONLY_MESSAGE;
    }
}
