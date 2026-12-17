package com.fk.next.server.ingest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fk.next.server.admin.ConfigService;
import com.fk.next.server.admin.LlmTraceService;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * 扫描件 VLM 路由(M1 表多模态:Docling 主 + VLM 双级路由的 VLM 级)。
 * PDF 无文本层/文本过短 → 逐页渲染 PNG(≤10 页,110dpi)→ OpenAI 兼容 chat vision 抽取 Markdown。
 * 配置键:vlm.base-url / vlm.api-key / vlm.model(如 qwen-vl-max);未配置时扫描件明确报错(不静默丢内容)。
 * 表格输出要求 Markdown 表格(2.x WP2 纪律);trace scene=vlm 进用量护栏。
 */
@Service
public class VlmParseService {

    private static final Logger log = LoggerFactory.getLogger(VlmParseService.class);
    private static final int MAX_PAGES = 10;
    private static final float DPI = 110f;
    private static final int MIN_TEXT_CHARS = 40;

    private final ConfigService config;
    private final LlmTraceService trace;
    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public VlmParseService(ConfigService config, LlmTraceService trace) {
        this.config = config;
        this.trace = trace;
    }

    public boolean enabled() {
        return !config.get("vlm.base-url").isBlank() && !config.get("vlm.api-key").isBlank();
    }

    /** 判定是否需要 VLM 路由 */
    public boolean needsVlm(String extractedText) {
        return extractedText == null || extractedText.strip().length() < MIN_TEXT_CHARS;
    }

    public String parseScannedPdf(byte[] pdfBytes) throws Exception {
        if (!enabled()) {
            throw new IllegalArgumentException("扫描件需 VLM 路由,但 vlm.* 未配置(管理界面可配)");
        }
        StringBuilder md = new StringBuilder();
        long t0 = System.currentTimeMillis();
        int tokensApprox = 0;
        try (PDDocument doc = Loader.loadPDF(pdfBytes)) {
            PDFRenderer renderer = new PDFRenderer(doc);
            int pages = Math.min(doc.getNumberOfPages(), MAX_PAGES);
            for (int i = 0; i < pages; i++) {
                BufferedImage img = renderer.renderImageWithDPI(i, DPI);
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                ImageIO.write(img, "png", bos);
                String b64 = Base64.getEncoder().encodeToString(bos.toByteArray());
                String pageMd = visionCall(b64, i + 1, pages);
                tokensApprox += pageMd.length() / 2 + 1000; // 图像 token 近似(1k/页)
                md.append(pageMd).append("\n\n");
            }
        }
        trace.record("vlm", config.get("vlm.model"), System.currentTimeMillis() - t0, tokensApprox, 0, null);
        return md.toString().strip();
    }

    private String visionCall(String base64Png, int page, int total) throws Exception {
        String body = json.writeValueAsString(Map.of(
                "model", config.get("vlm.model"),
                "messages", List.of(Map.of(
                        "role", "user",
                        "content", List.of(
                                Map.of("type", "text", "text",
                                        "这是扫描文档的第 " + page + "/" + total + " 页。"
                                                + "请抽取为 Markdown:保留标题层级、段落与表格(表格用 Markdown 表格语法);"
                                                + "只输出文档内容,不要解释。"),
                                Map.of("type", "image_url",
                                        "image_url", Map.of("url", "data:image/png;base64," + base64Png)))))));
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(config.get("vlm.base-url").replaceAll("/+$", "") + "/chat/completions"))
                .header("Authorization", "Bearer " + config.get("vlm.api-key"))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(60))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) {
            throw new IllegalStateException("VLM HTTP " + resp.statusCode() + ": "
                    + resp.body().substring(0, Math.min(resp.body().length(), 200)));
        }
        JsonNode n = json.readTree(resp.body());
        return n.path("choices").path(0).path("message").path("content").asText("");
    }
}
