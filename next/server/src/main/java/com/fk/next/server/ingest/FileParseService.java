package com.fk.next.server.ingest;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 进程内轻解析(M1-B):TXT/MD 直读、HTML 去标签、PDF 取文本层(PDFBox)。
 *
 * 定位是"自动起草的素材源",不是展示级解析:表格/图片锚点留 M1 混合检索阶段。
 * D9 定案后整体替换为 Docling 独立服务(扫描件 VLM 双级路由),本类即替换面——
 * 调用方只依赖 parse(name, bytes) 签名。
 */
@Service
public class FileParseService {

    public static final Set<String> SUPPORTED = Set.of("txt", "md", "html", "htm", "pdf", "docx", "pptx", "xlsx");
    private static final int MAX_CHARS = 200_000; // 解析产物上限(同 2.x 预览截断纪律)
    private static final int XLSX_MAX_ROWS = 200;  // 单 sheet 行护栏(宽表截断,文档注明)

    private final VlmParseService vlm;

    public FileParseService(VlmParseService vlm) {
        this.vlm = vlm;
    }

    /** @return 解析文本;不支持/无文本层且 VLM 未配置抛 IllegalArgumentException */
    public String parse(String name, byte[] bytes) throws IOException {
        String ext = ext(name);
        if (!SUPPORTED.contains(ext)) {
            throw new IllegalArgumentException("不支持的格式: ." + ext + "(当前支持 " + SUPPORTED + ")");
        }
        String text = switch (ext) {
            case "txt", "md" -> new String(bytes, StandardCharsets.UTF_8);
            case "html", "htm" -> stripHtml(new String(bytes, StandardCharsets.UTF_8));
            case "pdf" -> parsePdf(bytes);
            case "docx" -> parseDocx(bytes);
            case "pptx" -> parsePptx(bytes);
            case "xlsx" -> parseXlsx(bytes);
            default -> throw new IllegalArgumentException("unsupported: " + ext);
        };
        // M1 多模态:PDF 无文本层 → VLM 双级路由(扫描件)
        if ("pdf".equals(ext) && vlm.needsVlm(text)) {
            try {
                text = vlm.parseScannedPdf(bytes);
            } catch (Exception e) {
                throw new IllegalArgumentException(e.getMessage());
            }
        }
        text = text.replace('\u0000', ' ').strip();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("解析结果为空(扫描件需 VLM 路由:管理界面配置 vlm.*)");
        }
        return text.length() > MAX_CHARS ? text.substring(0, MAX_CHARS) : text;
    }

    private String parsePdf(byte[] bytes) throws IOException {
        try (PDDocument doc = Loader.loadPDF(bytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            return stripper.getText(doc);
        }
    }

    /** DOCX:段落 + 表格(转 Markdown 表格保结构) */
    private String parseDocx(byte[] bytes) throws IOException {
        try (org.apache.poi.xwpf.usermodel.XWPFDocument doc =
                     new org.apache.poi.xwpf.usermodel.XWPFDocument(new java.io.ByteArrayInputStream(bytes))) {
            StringBuilder sb = new StringBuilder();
            // POI 正文顺序遍历:paragraphs 与 tables 按文档序(body elements)
            for (org.apache.poi.xwpf.usermodel.IBodyElement el : doc.getBodyElements()) {
                if (el instanceof org.apache.poi.xwpf.usermodel.XWPFParagraph p) {
                    String t = p.getText().strip();
                    if (t.isEmpty()) continue;
                    String style = p.getStyle();
                    if (style != null && style.matches("(?i).*heading.?([1-6]).*")) {
                        int level = Integer.parseInt(style.replaceAll("(?i).*heading.?([1-6]).*", "$1"));
                        sb.append("#".repeat(Math.min(Math.max(level, 1), 6))).append(' ');
                    }
                    sb.append(t).append("\n\n");
                } else if (el instanceof org.apache.poi.xwpf.usermodel.XWPFTable table) {
                    sb.append(markdownTable(table.getRow(0).getTableCells().size(),
                            table.getRows().stream()
                                    .map(r -> r.getTableCells().stream()
                                            .map(c -> c.getText().strip().replace("\n", " "))
                                            .toList())
                                    .toList()));
                }
            }
            return sb.toString();
        }
    }

    /** PPTX:逐页 → 标题行 + 文本;表格转 Markdown */
    private String parsePptx(byte[] bytes) throws IOException {
        try (org.apache.poi.xslf.usermodel.XMLSlideShow ppt =
                     new org.apache.poi.xslf.usermodel.XMLSlideShow(new java.io.ByteArrayInputStream(bytes))) {
            StringBuilder sb = new StringBuilder();
            int n = 0;
            for (org.apache.poi.xslf.usermodel.XSLFSlide slide : ppt.getSlides()) {
                n++;
                sb.append("\n## 第 ").append(n).append(" 页\n\n");
                for (org.apache.poi.xslf.usermodel.XSLFShape shape : slide.getShapes()) {
                    if (shape instanceof org.apache.poi.xslf.usermodel.XSLFTextShape ts) {
                        String t = ts.getText().strip();
                        if (!t.isEmpty()) sb.append(t).append("\n\n");
                    } else if (shape instanceof org.apache.poi.xslf.usermodel.XSLFTable table) {
                        List<List<String>> rows = new ArrayList<>();
                        for (org.apache.poi.xslf.usermodel.XSLFTableRow r : table.getRows()) {
                            List<String> cells = new ArrayList<>();
                            for (org.apache.poi.xslf.usermodel.XSLFTableCell c : r.getCells()) {
                                cells.add(c.getText().strip().replace("\n", " "));
                            }
                            rows.add(cells);
                        }
                        if (!rows.isEmpty()) sb.append(markdownTable(rows.get(0).size(), rows));
                    }
                }
            }
            return sb.toString();
        }
    }

    /** XLSX:逐 sheet → 二级标题 + Markdown 表格(单 sheet 行护栏) */
    private String parseXlsx(byte[] bytes) throws IOException {
        try (org.apache.poi.xssf.usermodel.XSSFWorkbook wb =
                     new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(bytes))) {
            org.apache.poi.ss.usermodel.DataFormatter fmt = new org.apache.poi.ss.usermodel.DataFormatter();
            StringBuilder sb = new StringBuilder();
            for (org.apache.poi.ss.usermodel.Sheet sheet : wb) {
                sb.append("\n## ").append(sheet.getSheetName()).append("\n\n");
                List<List<String>> rows = new ArrayList<>();
                int rowNo = 0;
                for (org.apache.poi.ss.usermodel.Row row : sheet) {
                    if (rowNo++ >= XLSX_MAX_ROWS) {
                        rows.add(List.of("…(超过 " + XLSX_MAX_ROWS + " 行,已截断)"));
                        break;
                    }
                    List<String> cells = new ArrayList<>();
                    for (int c = 0; c < row.getLastCellNum(); c++) {
                        org.apache.poi.ss.usermodel.Cell cell = row.getCell(c);
                        cells.add(cell == null ? "" : fmt.formatCellValue(cell).strip());
                    }
                    rows.add(cells);
                }
                if (!rows.isEmpty()) sb.append(markdownTable(rows.get(0).size(), rows));
            }
            return sb.toString();
        }
    }

    /** 行列表 → Markdown 表格(首行表头 + 分隔行) */
    private String markdownTable(int cols, List<List<String>> rows) {
        StringBuilder sb = new StringBuilder("| ");
        for (int c = 0; c < cols; c++) {
            sb.append(rows.get(0).size() > c ? cell(rows.get(0).get(c)) : "").append(" | ");
        }
        sb.append('\n').append("|");
        for (int c = 0; c < cols; c++) sb.append(" --- |");
        sb.append('\n');
        for (int r = 1; r < rows.size(); r++) {
            sb.append("| ");
            for (int c = 0; c < cols; c++) {
                sb.append(rows.get(r).size() > c ? cell(rows.get(r).get(c)) : "").append(" | ");
            }
            sb.append('\n');
        }
        return sb.append('\n').toString();
    }

    private String cell(String s) {
        return s == null ? "" : s.replace("|", "\\|").replace("\n", " ");
    }

    /** 去 script/style 与标签、还原常见实体——草稿素材级,不求展示保真 */
    private String stripHtml(String html) {
        String s = html.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", " ");
        s = s.replaceAll("(?is)<br\\s*/?>|</p>|</div>|</li>|</h[1-6]>", "\n");
        s = s.replaceAll("(?s)<[^>]+>", " ");
        s = s.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
             .replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&");
        return s.replaceAll("[ \t]+", " ").replaceAll("\n{3,}", "\n\n");
    }

    private String ext(String name) {
        int i = name == null ? -1 : name.lastIndexOf('.');
        return i < 0 ? "" : name.substring(i + 1).toLowerCase(Locale.ROOT);
    }
}
