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
 * 连接器导入(M3-A):zip/markdown 批量导入 → DRAFT 页(人审核转正)。
 * 覆盖:Kive 导出包回灌(pages/*.md)、Confluence/语雀迁移产物(markdown 批量导出包)、
 * 2.x 存量升级通道的前置形态(2.x 导出 markdown 包);OA/网盘目录同步留 M3 后续(需企业凭证)。
 * 标题取 md 首个一级标题,缺省用文件名。
 */
@RestController
@RequestMapping("/api/import")
public class ZipImportController {

    private static final long MAX_BYTES = 100L * 1024 * 1024;
    private static final int MAX_ENTRIES = 500;

    private final PageRepository pages;
    private final SpaceService spaces;

    public ZipImportController(PageRepository pages, SpaceService spaces) {
        this.pages = pages;
        this.spaces = spaces;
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
                if (e.isDirectory() || !e.getName().toLowerCase().endsWith(".md")) continue;
                if (count++ >= MAX_ENTRIES) break;
                String md = readEntry(zin);
                String title = titleOf(md, e.getName());
                pages.createAiDraft(spaceId, title, md, md, "连接器导入: " + e.getName());
                created.add(title);
            }
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "zip 解析失败: " + ex.getMessage());
        }
        if (created.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "zip 内无 .md 文件");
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

    private String titleOf(String md, String entryName) {
        for (String line : md.split("\n")) {
            String t = line.strip();
            if (t.startsWith("# ")) {
                String title = t.substring(2).strip();
                if (!title.isEmpty()) return title.length() > 200 ? title.substring(0, 200) : title;
            }
        }
        String name = entryName.contains("/") ? entryName.substring(entryName.lastIndexOf('/') + 1) : entryName;
        name = name.replaceAll("(?i)\\.md$", "");
        return name.isEmpty() ? "imported" : (name.length() > 200 ? name.substring(0, 200) : name);
    }
}
