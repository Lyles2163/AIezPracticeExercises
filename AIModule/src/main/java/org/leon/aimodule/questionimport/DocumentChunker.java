package org.leon.aimodule.questionimport;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 大文档语义分片器（双约束：字符数上限 + 有效非空行数上限）。
 *
 * <p>为什么必须双约束：像「四六级高频 700 词.docx」这类短行高密度词表总字数可能仅 2~3 万字，
 * 若只按字符切，单片会被塞进 100+ 词条，导致大模型单次输出 JSON 截断或漏词。
 * 同时限制 {@code maxNonEmptyLines} 后，词表文档可稳定切为每片 ~30 词的均匀片段；
 * 对多行试题（题干 + 选项 + 答案 + 解析），则尽量保持完整题块不拆散。
 */
@Component
public class DocumentChunker {

    public static final int DEFAULT_MAX_CHARS = 3_500;
    public static final int DEFAULT_MAX_NON_EMPTY_LINES = 35;
    public static final int DEFAULT_MAX_CHUNKS = 120;

    private static final Pattern HEADING_LINE = Pattern.compile(
            "^\\s*(#{1,6}\\s+.+|第[一二三四五六七八九十百千万\\d]+[章节部分讲篇单元].*)$");

    private static final Pattern QUESTION_START_LINE = Pattern.compile(
            "^\\s*(?:\\d{1,4}[\\.、\\)）]\\s*|[\\(（]\\d{1,4}[\\)）]\\s*|第\\s*\\d{1,4}\\s*题[:：\\.、\\s]*|Q\\d{1,4}[\\.:：\\s]+).+");

    private static final Pattern QUESTION_CONTINUATION_LINE = Pattern.compile(
            "^\\s*(?:[A-Ha-h][\\.、\\)）:：]\\s*|选项[:：]|答案[:：]|参考答案[:：]|正确答案[:：]|解析[:：]|解释[:：]|考点[:：]|难度[:：]|标签[:：]|Answer\\s*[:：]|Explanation\\s*[:：]).*");

    public record TextChunk(
            int index,
            String text,
            int nonEmptyLines,
            String sectionHint
    ) {
    }

    public record ChunkPlan(
            List<TextChunk> chunks,
            boolean chunksTruncated,
            int droppedUnits
    ) {
    }

    private record SemanticUnit(String text, int nonEmptyLines, String sectionHint) {
    }

    public ChunkPlan chunk(String fullText) {
        return chunk(fullText, DEFAULT_MAX_CHARS, DEFAULT_MAX_NON_EMPTY_LINES, DEFAULT_MAX_CHUNKS);
    }

    public ChunkPlan chunk(String fullText, int maxChars, int maxNonEmptyLines, int maxChunks) {
        if (fullText == null || fullText.isBlank()) {
            return new ChunkPlan(List.of(), false, 0);
        }
        int safeMaxChars = Math.max(400, maxChars);
        int safeMaxLines = Math.max(5, maxNonEmptyLines);
        int safeMaxChunks = Math.max(1, maxChunks);

        List<SemanticUnit> units = parseUnits(fullText, safeMaxChars);
        List<TextChunk> chunks = new ArrayList<>();
        StringBuilder buf = new StringBuilder();
        int curLines = 0;
        String curHint = "";
        boolean truncated = false;
        int dropped = 0;

        for (int i = 0; i < units.size(); i++) {
            SemanticUnit unit = units.get(i);
            int separatorLen = buf.isEmpty() ? 0 : 1;
            boolean wouldExceedChars = !buf.isEmpty() && (buf.length() + separatorLen + unit.text().length() > safeMaxChars);
            boolean wouldExceedLines = !buf.isEmpty() && (curLines + unit.nonEmptyLines() > safeMaxLines);

            if (wouldExceedChars || wouldExceedLines) {
                if (chunks.size() >= safeMaxChunks) {
                    truncated = true;
                    dropped = units.size() - i;
                    buf.setLength(0);
                    break;
                }
                chunks.add(new TextChunk(chunks.size(), buf.toString().trim(), curLines, curHint));
                buf.setLength(0);
                curLines = 0;
                curHint = unit.sectionHint();
            }

            if (buf.isEmpty()) {
                curHint = unit.sectionHint();
            } else {
                buf.append('\n');
            }
            buf.append(unit.text());
            curLines += unit.nonEmptyLines();
        }

        if (!buf.isEmpty()) {
            if (chunks.size() < safeMaxChunks) {
                chunks.add(new TextChunk(chunks.size(), buf.toString().trim(), curLines, curHint));
            } else {
                truncated = true;
                dropped += 1;
            }
        }

        return new ChunkPlan(chunks, truncated, dropped);
    }

    /**
     * 将某分片沿中间行边界一分为二，用于单分片 JSON 输出截断后的自动二分自愈重试。
     */
    public List<TextChunk> splitInHalf(TextChunk chunk) {
        if (chunk == null || chunk.text() == null || chunk.text().isBlank()) {
            return List.of();
        }
        String text = chunk.text().trim();
        String[] lines = text.split("\n", -1);
        if (lines.length >= 2) {
            int mid = lines.length / 2;
            int splitAt = findBestLineSplit(lines, mid);
            String left = joinRange(lines, 0, splitAt).trim();
            String right = joinRange(lines, splitAt, lines.length).trim();
            if (!left.isEmpty() && !right.isEmpty()) {
                return List.of(
                        new TextChunk(chunk.index(), left, countNonEmptyLines(left), chunk.sectionHint()),
                        new TextChunk(chunk.index(), right, countNonEmptyLines(right), chunk.sectionHint())
                );
            }
        }
        if (text.length() < 80) {
            return List.of(chunk);
        }
        int midChar = text.length() / 2;
        int splitChar = findBestCharSplit(text, midChar);
        String left = text.substring(0, splitChar).trim();
        String right = text.substring(splitChar).trim();
        if (left.isEmpty() || right.isEmpty()) {
            return List.of(chunk);
        }
        return List.of(
                new TextChunk(chunk.index(), left, countNonEmptyLines(left), chunk.sectionHint()),
                new TextChunk(chunk.index(), right, countNonEmptyLines(right), chunk.sectionHint())
        );
    }

    private List<SemanticUnit> parseUnits(String fullText, int maxChars) {
        String normalized = fullText.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n", -1);

        List<SemanticUnit> units = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int currentLines = 0;
        boolean inQuestionBlock = false;
        String sectionHint = "";

        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty()) {
                flushUnit(units, current, currentLines, sectionHint, maxChars);
                current.setLength(0);
                currentLines = 0;
                inQuestionBlock = false;
                continue;
            }

            if (HEADING_LINE.matcher(line).matches()) {
                flushUnit(units, current, currentLines, sectionHint, maxChars);
                current.setLength(0);
                currentLines = 0;
                inQuestionBlock = false;
                sectionHint = trimHint(line);
                current.append(line);
                currentLines = 1;
                flushUnit(units, current, currentLines, sectionHint, maxChars);
                current.setLength(0);
                currentLines = 0;
                continue;
            }

            if (QUESTION_START_LINE.matcher(line).matches()) {
                flushUnit(units, current, currentLines, sectionHint, maxChars);
                current.setLength(0);
                currentLines = 0;
                current.append(line);
                currentLines = 1;
                inQuestionBlock = true;
                continue;
            }

            if (inQuestionBlock && QUESTION_CONTINUATION_LINE.matcher(line).matches()
                    && current.length() + 1 + line.length() <= maxChars) {
                current.append('\n').append(line);
                currentLines++;
                continue;
            }

            // 非试题续行（例如词表逐行词条、普通独立行）：单独成单元，既保留原文顺序又可精准按行上限封片
            flushUnit(units, current, currentLines, sectionHint, maxChars);
            current.setLength(0);
            currentLines = 0;
            inQuestionBlock = false;
            current.append(line);
            currentLines = 1;
            flushUnit(units, current, currentLines, sectionHint, maxChars);
            current.setLength(0);
            currentLines = 0;
        }

        flushUnit(units, current, currentLines, sectionHint, maxChars);
        return units;
    }

    private void flushUnit(List<SemanticUnit> out,
                           StringBuilder buf,
                           int lineCount,
                           String sectionHint,
                           int maxChars) {
        if (buf.isEmpty()) {
            return;
        }
        String text = buf.toString().trim();
        if (text.isEmpty()) {
            return;
        }
        if (text.length() <= maxChars) {
            out.add(new SemanticUnit(text, Math.max(1, lineCount), sectionHint));
            return;
        }
        // 超长单段（例如无换行的整页 PDF）：沿标点切分为不超过 maxChars 的子段
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(text.length(), start + maxChars);
            if (end < text.length()) {
                int cut = findBackwardBreak(text, start, end);
                if (cut > start + maxChars / 3) {
                    end = cut;
                }
            }
            String part = text.substring(start, end).trim();
            if (!part.isEmpty()) {
                out.add(new SemanticUnit(part, countNonEmptyLines(part), sectionHint));
            }
            start = end;
        }
    }

    private static int findBestLineSplit(String[] lines, int mid) {
        int window = Math.max(1, lines.length / 4);
        int low = Math.max(1, mid - window);
        int high = Math.min(lines.length - 1, mid + window);
        int best = mid;
        int bestScore = Integer.MIN_VALUE;
        for (int i = low; i <= high; i++) {
            String trimmed = lines[i].trim();
            int score = -Math.abs(i - mid);
            if (trimmed.isEmpty()) {
                score += 100;
            } else if (HEADING_LINE.matcher(trimmed).matches() || QUESTION_START_LINE.matcher(trimmed).matches()) {
                score += 60;
            } else if (QUESTION_CONTINUATION_LINE.matcher(trimmed).matches()) {
                score -= 80;
            }
            if (score > bestScore) {
                bestScore = score;
                best = i;
            }
        }
        return best;
    }

    private static int findBestCharSplit(String text, int mid) {
        int window = Math.min(200, text.length() / 4);
        for (int delta = 0; delta <= window; delta++) {
            int right = mid + delta;
            if (right < text.length() - 1 && isSentenceBoundary(text.charAt(right))) {
                return right + 1;
            }
            int left = mid - delta;
            if (left > 1 && isSentenceBoundary(text.charAt(left))) {
                return left + 1;
            }
        }
        return mid;
    }

    private static int findBackwardBreak(String text, int start, int end) {
        for (int i = end - 1; i > start; i--) {
            char c = text.charAt(i);
            if (c == '\n' || isSentenceBoundary(c)) {
                return i + 1;
            }
        }
        return end;
    }

    private static boolean isSentenceBoundary(char c) {
        return c == '。' || c == '！' || c == '？' || c == '；' || c == '.' || c == '!' || c == '?' || c == ';';
    }

    private static String joinRange(String[] lines, int from, int to) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < to; i++) {
            if (i > from) {
                sb.append('\n');
            }
            sb.append(lines[i]);
        }
        return sb.toString();
    }

    private static int countNonEmptyLines(String text) {
        int count = 0;
        for (String line : text.split("\n")) {
            if (!line.trim().isEmpty()) {
                count++;
            }
        }
        return Math.max(1, count);
    }

    private static String trimHint(String line) {
        String cleaned = line.replaceFirst("^#+\\s*", "").trim();
        return cleaned.length() > 40 ? cleaned.substring(0, 40) : cleaned;
    }
}
