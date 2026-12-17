package com.fk.next.server.page;

import com.fk.next.server.space.SpaceService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 页面 CRUD（M0：markdown 全文读写；M1-E：空间 ACL 强制 READ/WRITE/ADMIN） */
@RestController
@RequestMapping("/api/pages")
public class PageController {

    private final PageRepository pages;
    private final SpaceService spaces;

    public PageController(PageRepository pages, SpaceService spaces) {
        this.pages = pages;
        this.spaces = spaces;
    }

    public record PageInput(String title, String contentMd, String spaceId, String baseUpdatedAt) {}

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(defaultValue = "default") String spaceId,
                                          @RequestParam(required = false) String status,
                                          HttpServletRequest request) {
        spaces.requireRead(spaceId, spaces.actor(request));
        return pages.listBySpace(spaceId, status).stream()
                .map(p -> Map.<String, Object>of(
                        "id", p.id(), "title", p.title(),
                        "status", p.status(), "version", p.version(),
                        "aiGenerated", p.aiGenerated(),
                        "sourceSummary", p.sourceSummary() == null ? "" : p.sourceSummary(),
                        "updatedAt", String.valueOf(p.updatedAt())))
                .toList();
    }

    @PostMapping
    public PageRepository.Page create(@RequestBody PageInput in, HttpServletRequest request) {
        String spaceId = in.spaceId() == null ? "default" : in.spaceId();
        spaces.requireWrite(spaceId, spaces.actor(request));
        return pages.create(spaceId, in.title(), in.contentMd(), spaces.actor(request).username());
    }

    @GetMapping("/{id}")
    public ResponseEntity<PageRepository.Page> get(@PathVariable String id, HttpServletRequest request) {
        return pages.findById(id)
                .map(p -> {
                    spaces.requireRead(p.spaceId(), spaces.actor(request));
                    return ResponseEntity.ok(p);
                })
                .orElse(ResponseEntity.notFound().build());
    }

    /** M2-F diff 视图数据面:AI 原始快照(审核台区分 AI 产出与人工修改) */
    @GetMapping("/{id}/ai-draft")
    public ResponseEntity<?> aiDraft(@PathVariable String id, HttpServletRequest request) {
        return pages.findById(id)
                .map(p -> {
                    spaces.requireWrite(p.spaceId(), spaces.actor(request));
                    return ResponseEntity.ok(Map.of(
                            "aiDraftMd", pages.findAiDraft(id) == null ? "" : pages.findAiDraft(id),
                            "currentMd", p.contentMd() == null ? "" : p.contentMd(),
                            "aiGenerated", p.aiGenerated()));
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> save(@PathVariable String id, @RequestBody PageInput in,
                                  HttpServletRequest request) {
        return pages.findById(id)
                .map(p -> {
                    spaces.requireWrite(p.spaceId(), spaces.actor(request));
                    // M2-D 发布合并先行件:乐观并发——baseUpdatedAt 与服务端不一致 → 409(他人已改)
                    if (in.baseUpdatedAt() != null && !in.baseUpdatedAt().isEmpty()
                            && !String.valueOf(p.updatedAt()).equals(in.baseUpdatedAt())) {
                        return ResponseEntity.status(409).body(Map.of(
                                "error", "page modified by other",
                                "serverUpdatedAt", String.valueOf(p.updatedAt()),
                                "serverContent", p.contentMd() == null ? "" : p.contentMd()));
                    }
                    pages.updateContent(id, in.title(), in.contentMd());
                    return ResponseEntity.ok(pages.findById(id).orElseThrow());
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable String id, HttpServletRequest request) {
        return pages.findById(id)
                .map(p -> {
                    spaces.requireAdmin(p.spaceId(), spaces.actor(request));
                    return Map.<String, Object>of("deleted", pages.delete(id) > 0);
                })
                .orElse(Map.of("deleted", false));
    }
}
