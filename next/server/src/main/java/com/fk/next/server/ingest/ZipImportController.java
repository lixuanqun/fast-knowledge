package com.fk.next.server.ingest;

import com.fk.next.server.page.PageRepository;
import com.fk.next.server.space.SpaceService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 连接器导入(M3):zip/markdown 批量导入 → DRAFT 页(人审核转正)。
 * 格式感知覆盖迁移场景:Kive 导出包回灌(pages/*.md)、**Confluence 空间 HTML 导出包**、
 * **语雀知识库 Markdown 导出包**(两者为各自官方导出形态);标题取 md 首 H1 / html title 或 h1。
 * OA/网盘目录同步见 ConnectorSyncService(定时扫目录)。
 */
@RestController
@RequestMapping("/api/import")
public class ZipImportController {

    private static final long MAX_BYTES = 100L * 1024 * 1024;
    private static final int MAX_ENTRIES = 500;

    private final PageRepository pages;
    private final SpaceService spaces;
    private final FileParseService parser;

    public ZipImportController(PageRepository pages, SpaceService spaces, FileParseService parser) {
        this.pages = pages;
        this.spaces = spaces;
        this.parser = parser;
    }

    @PostMapping("/zip")
    public Map<String, Object> importZip(@RequestParam("file") MultipartFile file,
                                         @RequestParam(defaultValue = "default") String spaceId,
                                         HttpServletRequest request) {
        spaces.requireWrite(spaceId, spaces.actor(request));
        if (file == null || file.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "file required");
        if (file.getSize() > MAX_BYTES) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "zip too large (>100MB)");
        List<String> created = new ArrayList<>();
        try (ZipInputStream zin = new ZipInputStream(file.getInputStream(), StandardCharsets.UTF_8)) {
            ZipEntry e;
            int count = 0;
            while ((e = zin.getNextEntry()) != null) {
                String lower = e.getName().toLowerCase();
                boolean isMd = lower.endsWith(".md");
                boolean isHtml = lower.endsWith(".html") || lower.endsWith(".htm");
                if (e.isDirectory() || (!isMd && !isHtml)) continue;
                if (count++ >= MAX_ENTRIES) break;
                String raw = readEntry(zin);
                String md;
                String title;
                if (isHtml) {
                    title = htmlTitle(raw, e.getName());
                    md = parser.parse(e.getName(), raw.getBytes(StandardCharsets.UTF_8));
                } else {
                    md = raw;
                    title = mdTitle(raw, e.getName());
                }
                pages.createAiDraft(spaceId, title, md, md, "连接器导入: " + e.getName());
                created.add(title);
            }
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "zip 解析失败: " + ex.getMessage());
        }
        if (created.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "zip 内无 .md/.html 文件");
        }
        return Map.of("imported", created.size(), "titles", created);
    }

    private String readEntry(ZipInputStream zin) throws java.io.IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = zin.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toString(StandardCharsets.UTF_8);
    }

    private String mdTitle(String md, String entryName) {
        for (String line : md.split("\n")) {
            String t = line.strip();
            if (t.startsWith("# ")) {
                String title = t.substring(2).strip();
                if (!title.isEmpty()) return cap(title);
            }
        }
        return cap(baseName(entryName).replaceAll("(?i)\\.md$", ""));
    }

    /** Confluence 导出 html:优先 title 标签,退化首个 h1,再退化文件名 */
    private String htmlTitle(String html, String entryName) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?is)<title[^>]*>(.*?)</title>").matcher(html);
        if (m.find()) {
            String t = m.group(1).strip();
            if (!t.isEmpty()) return cap(t);
        }
        m = java.util.regex.Pattern.compile("(?is)<h1[^>]*>(.*?)</h1>").matcher(html);
        if (m.find()) {
            String t = m.group(1).replaceAll("(?s)<[^>]+>", "").strip();
            if (!t.isEmpty()) return cap(t);
        }
        return cap(baseName(entryName).replaceAll("(?i)\\.html?$", ""));
    }

    private String baseName(String path) {
        return path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path;
    }

    private String cap(String s) {
        s = s.strip();
        if (s.isEmpty()) return "imported";
        return s.length() > 200 ? s.substring(0, 200) : s;
    }
}
