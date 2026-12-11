package org.leon.aimodule.questionimport;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 跨分片题干归一化去重器（线程安全，单次导入任务持有一个实例）。
 *
 * <p>忽略前置题号（如 {@code 1.}、{@code (2)}、{@code 第3题：}）、全半角差异、多余空格与大小写，
 * 避免分片边界或原文重复条目被重复写入个人题库。
 */
public class QuestionDeduplicator {

    private static final Pattern LEADING_NUMBER = Pattern.compile(
            "^\\s*(?:第\\s*\\d{1,5}\\s*题\\s*[:：\\.、]?|[\\(（]?\\d{1,5}[\\)）\\.、:：]\\s*|Q\\d{1,5}[\\.:：\\s]+)");

    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");

    private final Set<String> seenKeys = new HashSet<>();
    private int totalDuplicates = 0;

    public record DedupeResult(
            List<QuestionImportDtos.ExtractedQuestion> unique,
            int duplicateCount
    ) {
    }

    public synchronized DedupeResult filterNew(List<QuestionImportDtos.ExtractedQuestion> incoming) {
        if (incoming == null || incoming.isEmpty()) {
            return new DedupeResult(List.of(), 0);
        }
        List<QuestionImportDtos.ExtractedQuestion> unique = new ArrayList<>(incoming.size());
        int dup = 0;
        for (QuestionImportDtos.ExtractedQuestion q : incoming) {
            if (q == null || q.getTitle() == null || q.getTitle().isBlank()) {
                continue;
            }
            String key = normalizeTitle(q.getTitle());
            if (key.isEmpty()) {
                continue;
            }
            if (seenKeys.add(key)) {
                unique.add(q);
            } else {
                dup++;
                totalDuplicates++;
            }
        }
        return new DedupeResult(unique, dup);
    }

    public synchronized int totalDuplicates() {
        return totalDuplicates;
    }

    public synchronized int uniqueCount() {
        return seenKeys.size();
    }

    public static String normalizeTitle(String title) {
        if (title == null) {
            return "";
        }
        String s = toHalfWidth(title.trim());
        for (int i = 0; i < 2; i++) {
            String stripped = LEADING_NUMBER.matcher(s).replaceFirst("").trim();
            if (stripped.equals(s)) {
                break;
            }
            s = stripped;
        }
        s = MULTI_SPACE.matcher(s).replaceAll(" ");
        return s.toLowerCase(Locale.ROOT).trim();
    }

    private static String toHalfWidth(String input) {
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '\u3000') {
                sb.append(' ');
            } else if (c >= '\uFF01' && c <= '\uFF5E') {
                sb.append((char) (c - 0xFEE0));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
