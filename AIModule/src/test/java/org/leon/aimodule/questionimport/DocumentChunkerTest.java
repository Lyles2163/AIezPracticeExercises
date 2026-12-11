package org.leon.aimodule.questionimport;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocumentChunkerTest {

    private final DocumentChunker chunker = new DocumentChunker();

    @Test
    void dense700WordVocabListSplitsByLineLimitWithoutLosingWords() {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 700; i++) {
            sb.append(i).append(". word").append(i).append(" v. 高频释义").append(i).append('\n');
        }
        DocumentChunker.ChunkPlan plan = chunker.chunk(sb.toString());

        assertFalse(plan.chunksTruncated());
        // 700 行按 35 行/片 => 20 片，每片可控在单次输出预算内
        assertEquals(20, plan.chunks().size());
        assertTrue(plan.chunks().stream().allMatch(c -> c.nonEmptyLines() <= DocumentChunker.DEFAULT_MAX_NON_EMPTY_LINES));
        String reassembled = String.join("\n", plan.chunks().stream().map(DocumentChunker.TextChunk::text).toList());
        assertTrue(reassembled.contains("word1 "));
        assertTrue(reassembled.contains("word350 "));
        assertTrue(reassembled.contains("word700 "));
    }

    @Test
    void examPaperKeepsQuestionOptionsAndAnswerTogether() {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 12; i++) {
            sb.append(i).append(". 第").append(i).append("道单选题题干内容？\n");
            sb.append("A. 选项一\n");
            sb.append("B. 选项二\n");
            sb.append("C. 选项三\n");
            sb.append("D. 选项四\n");
            sb.append("答案：A\n");
            sb.append("解析：这是第").append(i).append("题的解析。\n\n");
        }
        DocumentChunker.ChunkPlan plan = chunker.chunk(sb.toString(), 3_500, 21, 120);

        assertEquals(4, plan.chunks().size());
        for (DocumentChunker.TextChunk chunk : plan.chunks()) {
            // 每片必须完整成题：每个题干都有对应的「解析：」
            long qCount = chunk.text().lines().filter(l -> l.contains("道单选题题干")).count();
            long aCount = chunk.text().lines().filter(l -> l.startsWith("解析：")).count();
            assertEquals(qCount, aCount);
            assertEquals(3, qCount);
        }
    }

    @Test
    void splitInHalfDividesChunkCleanlyAtLineBoundary() {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 20; i++) {
            sb.append("word").append(i).append(" n. 含义").append(i).append('\n');
        }
        DocumentChunker.TextChunk chunk = new DocumentChunker.TextChunk(0, sb.toString().trim(), 20, "词汇");
        List<DocumentChunker.TextChunk> halves = chunker.splitInHalf(chunk);

        assertEquals(2, halves.size());
        assertTrue(halves.get(0).text().contains("word1 "));
        assertTrue(halves.get(1).text().contains("word20 "));
        assertEquals(20, halves.get(0).nonEmptyLines() + halves.get(1).nonEmptyLines());
    }

    @Test
    void extractFullAllowsOver28kCharsWithoutEarlyTruncation() {
        ImportFileTextExtractor extractor = new ImportFileTextExtractor();
        String big = "abandon v. 放弃；遗弃\n".repeat(3000); // ~48,000 chars (> 28,000)

        ImportFileTextExtractor.ExtractedText legacy = extractor.extract(big.getBytes(StandardCharsets.UTF_8), "vocab.txt");
        assertTrue(legacy.truncated());
        assertTrue(legacy.text().length() <= ImportFileTextExtractor.MAX_PROMPT_CHARS);

        ImportFileTextExtractor.ExtractedText full = extractor.extractFull(big.getBytes(StandardCharsets.UTF_8), "vocab.txt");
        assertFalse(full.truncated());
        assertTrue(full.text().length() > 40_000);
    }

    @Test
    void deduplicatorNormalizesNumbersWidthCaseAndWhitespace() {
        QuestionDeduplicator deduper = new QuestionDeduplicator();
        QuestionImportDtos.ExtractedQuestion q1 = new QuestionImportDtos.ExtractedQuestion(
                1, "1. TCP  三次握手的核心作用是什么？", List.of(), "\"A\"", "", 1, List.of());
        QuestionImportDtos.ExtractedQuestion q2 = new QuestionImportDtos.ExtractedQuestion(
                1, "第2题：ｔｃｐ 三次握手的核心作用是什么?", List.of(), "\"A\"", "", 1, List.of());
        QuestionImportDtos.ExtractedQuestion q3 = new QuestionImportDtos.ExtractedQuestion(
                3, "UDP 是无连接协议。", List.of(), "true", "", 1, List.of());

        QuestionDeduplicator.DedupeResult r1 = deduper.filterNew(List.of(q1, q2, q3));
        assertEquals(2, r1.unique().size());
        assertEquals(1, r1.duplicateCount());
        assertEquals(1, deduper.totalDuplicates());
    }
}
