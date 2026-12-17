package com.fk.next.server.ingest;

import com.fk.next.server.draft.DraftService;
import com.fk.next.server.page.PageRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

/**
 * 文档导入(M1-B,自动采集路径第一来源):
 *   上传 → 进程内解析(fk_file 留解析产物)→ AI 自动起草 DRAFT 候选 → 人审核转正。
 * 即 2.x"索引成功→Wiki 编译草稿"挂钩模式在 3.0 的产品化(搬设计不搬 Tika/langgraph4j)。
 *
 * 同步执行(解析+起草约数十秒);异步任务化与 DOCX/XLSX/PPTX、扫描件 VLM 留 D9 定案后批次。
 */
@RestController
@RequestMapping("/api/files")
public class ImportController {

    private static final long MAX_BYTES = 20L * 1024 * 1024;

    private final FileRepository files;
    private final FileParseService parser;
    private final DraftService drafts;
    private final com.fk.next.server.space.SpaceService spaces;

    public ImportController(FileRepository files, FileParseService parser, DraftService drafts,
                            com.fk.next.server.space.SpaceService spaces) {
        this.files = files;
        this.parser = parser;
        this.drafts = drafts;
        this.spaces = spaces;
    }

    @PostMapping("/import")
    public Map<String, Object> importFile(@RequestParam("file") MultipartFile file,
                                          @RequestParam(defaultValue = "default") String spaceId,
                                          jakarta.servlet.http.HttpServletRequest request) {
        spaces.requireWrite(spaceId, spaces.actor(request)); // M1-E ACL
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "file is required");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "file too large (>20MB)");
        }
        String name = file.getOriginalFilename() == null ? "unnamed" : file.getOriginalFilename();
        String fileId = files.create(name, file.getContentType(), file.getSize());
        try {
            String text = parser.parse(name, file.getBytes());
            files.markParsed(fileId, text);
            String topic = topicOf(name);
            PageRepository.Page page = drafts.draftBlocking(topic, text, fileId, spaceId);
            if (page == null) {
                return Map.of("fileId", fileId, "parsed", true, "drafted", false,
                        "reason", "AI 起草失败(见 fk_draft_task)");
            }
            files.setDraftPage(fileId, page.id());
            return Map.of("fileId", fileId, "parsed", true, "drafted", true,
                    "pageId", page.id(), "title", page.title());
        } catch (Exception e) {
            files.markFailed(fileId, String.valueOf(e.getMessage()));
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "解析失败: " + e.getMessage());
        }
    }

    /** 主题 = 去扩展名文件名 */
    private String topicOf(String name) {
        int i = name.lastIndexOf('.');
        String t = i > 0 ? name.substring(0, i) : name;
        return t.length() > 200 ? t.substring(0, 200) : t;
    }
}
