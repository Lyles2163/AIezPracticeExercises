package org.leon.aimodule.questionimport;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * AI 智能导题文件文本提取器。
 * 支持：.txt / .md / .markdown / .csv / .json / .docx / .doc / .pdf。
 */
@Component
public class ImportFileTextExtractor {

    public static final int MAX_FILE_BYTES = 15 * 1024 * 1024;
    public static final int MAX_PROMPT_CHARS = 28_000;
    public static final int MAX_FULL_CHARS = 400_000;
    public static final Set<String> ALLOWED_EXTENSIONS = Set.of(
            "txt", "md", "markdown", "csv", "json", "docx", "doc", "pdf");

    private static final Charset GBK = Charset.forName("GBK");

    public record ExtractedText(
            String fileName,
            String fileType,
            int originalChars,
            boolean truncated,
            String text
    ) {
    }

    public ExtractedText extract(byte[] bytes, String originalFileName) {
        return extractWithLimit(bytes, originalFileName, MAX_PROMPT_CHARS);
    }

    /** 提取完整正文供大文档分片识别使用（解除 2.8 万字单轮限制，保留 40 万字防 OOM 上限）。 */
    public ExtractedText extractFull(byte[] bytes, String originalFileName) {
        return extractWithLimit(bytes, originalFileName, MAX_FULL_CHARS);
    }

    private ExtractedText extractWithLimit(byte[] bytes, String originalFileName, int maxChars) {
        if (bytes == null || bytes.length == 0) {
            throw new QuestionImportException("上传文件不能为空");
        }
        if (bytes.length > MAX_FILE_BYTES) {
            throw new QuestionImportException("文件超过 15MB 上限，请拆分后上传");
        }
        String safeName = sanitizeFileName(originalFileName);
        String ext = extensionOf(safeName);
        if (!ALLOWED_EXTENSIONS.contains(ext)) {
            throw new QuestionImportException(
                    "不支持的文件格式（仅支持 .pdf / .docx / .doc / .md / .txt / .csv / .json）");
        }

        String fileType = "markdown".equals(ext) ? "md" : ext;
        String rawText = switch (fileType) {
            case "txt", "md", "csv", "json" -> decodePlainText(bytes);
            case "docx" -> extractDocx(bytes);
            case "doc" -> extractDoc(bytes);
            case "pdf" -> extractPdf(bytes);
            default -> throw new QuestionImportException("不支持的文件类型：" + ext);
        };

        String normalized = normalizeWhitespace(rawText);
        if (normalized.isBlank()) {
            throw new QuestionImportException("未能从文档中提取到可用文本（若是纯扫描版 PDF，请先转为可复制文字文档）");
        }

        int originalChars = normalized.length();
        boolean truncated = originalChars > maxChars;
        String promptText = truncated ? truncateOnLineBoundary(normalized, maxChars) : normalized;
        return new ExtractedText(safeName, fileType, originalChars, truncated, promptText);
    }

    private String decodePlainText(byte[] content) {
        byte[] body = stripBom(content);
        try {
            return strictDecode(body, StandardCharsets.UTF_8);
        } catch (CharacterCodingException ignored) {
            // UTF-8 失败再回退 GBK
        }
        try {
            return strictDecode(body, GBK);
        } catch (CharacterCodingException e) {
            throw new QuestionImportException("无法识别文本编码，请转换为 UTF-8 编码后重试");
        }
    }

    private String strictDecode(byte[] body, Charset charset) throws CharacterCodingException {
        CharsetDecoder decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        CharBuffer decoded = decoder.decode(ByteBuffer.wrap(body));
        return decoded.toString();
    }

    private static byte[] stripBom(byte[] content) {
        if (content.length >= 3
                && (content[0] & 0xFF) == 0xEF
                && (content[1] & 0xFF) == 0xBB
                && (content[2] & 0xFF) == 0xBF) {
            byte[] out = new byte[content.length - 3];
            System.arraycopy(content, 3, out, 0, out.length);
            return out;
        }
        return content;
    }

    private String extractDocx(byte[] bytes) {
        if (!isZipMagic(bytes)) {
            throw new QuestionImportException("文件不是有效的 .docx 文档");
        }
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            List<String> lines = new ArrayList<>();
            for (IBodyElement element : doc.getBodyElements()) {
                if (element instanceof XWPFParagraph p) {
                    String t = p.getText();
                    if (t != null && !t.isBlank()) {
                        lines.add(t);
                    }
                } else if (element instanceof XWPFTable table) {
                    for (XWPFTableRow row : table.getRows()) {
                        List<String> cells = new ArrayList<>();
                        for (XWPFTableCell cell : row.getTableCells()) {
                            String ct = cell.getText();
                            if (ct != null && !ct.isBlank()) {
                                cells.add(ct.trim());
                            }
                        }
                        if (!cells.isEmpty()) {
                            lines.add(String.join(" | ", cells));
                        }
                    }
                }
            }
            return String.join("\n", lines);
        } catch (QuestionImportException e) {
            throw e;
        } catch (Exception e) {
            throw new QuestionImportException("解析 .docx 文档失败：" + e.getMessage(), e);
        }
    }

    private String extractDoc(byte[] bytes) {
        if (!isOle2Magic(bytes)) {
            throw new QuestionImportException("文件不是有效的 .doc 文档（新版 Word 请保存为 .docx）");
        }
        try (HWPFDocument doc = new HWPFDocument(new ByteArrayInputStream(bytes));
             WordExtractor extractor = new WordExtractor(doc)) {
            String[] paragraphs = extractor.getParagraphText();
            if (paragraphs == null || paragraphs.length == 0) {
                return extractor.getText();
            }
            List<String> lines = new ArrayList<>(paragraphs.length);
            for (String p : paragraphs) {
                if (p != null) {
                    String cleaned = p.replace("\r", "").replace("\u0007", " ").stripTrailing();
                    if (!cleaned.isBlank()) {
                        lines.add(cleaned);
                    }
                }
            }
            return String.join("\n", lines);
        } catch (IOException | RuntimeException e) {
            throw new QuestionImportException("解析 .doc 文档失败：" + e.getMessage(), e);
        }
    }

    private String extractPdf(byte[] bytes) {
        if (!isPdfMagic(bytes)) {
            throw new QuestionImportException("文件不是有效的 .pdf 文档");
        }
        try (PDDocument doc = Loader.loadPDF(bytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            return stripper.getText(doc);
        } catch (Exception e) {
            throw new QuestionImportException("解析 .pdf 文档失败：" + e.getMessage(), e);
        }
    }

    private static boolean isZipMagic(byte[] b) {
        return b.length >= 4
                && (b[0] & 0xFF) == 0x50
                && (b[1] & 0xFF) == 0x4B
                && (b[2] & 0xFF) == 0x03
                && (b[3] & 0xFF) == 0x04;
    }

    private static boolean isOle2Magic(byte[] b) {
        return b.length >= 8
                && (b[0] & 0xFF) == 0xD0
                && (b[1] & 0xFF) == 0xCF
                && (b[2] & 0xFF) == 0x11
                && (b[3] & 0xFF) == 0xE0;
    }

    private static boolean isPdfMagic(byte[] b) {
        return b.length >= 4
                && b[0] == '%'
                && b[1] == 'P'
                && b[2] == 'D'
                && b[3] == 'F';
    }

    private static String normalizeWhitespace(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("\r\n", "\n")
                .replace('\r', '\n')
                .replaceAll("\n{3,}", "\n\n")
                .trim();
    }

    private static String truncateOnLineBoundary(String text, int maxChars) {
        if (text.length() <= maxChars) {
            return text;
        }
        int cut = text.lastIndexOf('\n', maxChars);
        if (cut < maxChars / 2) {
            cut = maxChars;
        }
        return text.substring(0, cut).trim();
    }

    public static String sanitizeFileName(String raw) {
        if (raw == null || raw.isBlank()) {
            return "未命名文档.txt";
        }
        String normalized = raw.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        String name = (slash >= 0 ? normalized.substring(slash + 1) : normalized).trim();
        if (name.length() > 255) {
            int dot = name.lastIndexOf('.');
            String ext = dot > 0 ? name.substring(dot) : "";
            name = name.substring(0, Math.max(1, 255 - ext.length())) + ext;
        }
        return name;
    }

    public static String baseNameOf(String fileName) {
        String safe = sanitizeFileName(fileName);
        int dot = safe.lastIndexOf('.');
        String base = dot > 0 ? safe.substring(0, dot) : safe;
        return base.isBlank() ? "AI 智能题库" : base.trim();
    }

    public static String extensionOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
