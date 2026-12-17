package com.fk.next.server.ingest;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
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

    public static final Set<String> SUPPORTED = Set.of("txt", "md", "html", "htm", "pdf");
    private static final int MAX_CHARS = 200_000; // 解析产物上限(同 2.x 预览截断纪律)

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
