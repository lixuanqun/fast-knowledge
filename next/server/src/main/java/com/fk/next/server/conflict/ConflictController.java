package com.fk.next.server.conflict;

import com.fk.next.server.page.PageRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 冲突裁决端点(M2-B):
 *   GET  /api/review/conflicts            OPEN 冲突候选(带新旧页标题/相似度)
 *   POST /api/conflicts/{id}/resolve      action=REPLACE|COEXIST|DISMISS(人裁决,留 decided_by)
 *
 * REPLACE 语义:旧页 → SUPERSEDED(superseded_by 指向新页),不删除;
 * 旧页自动退出 kb_search 召回(PUBLISHED 过滤),历史与取代关系可审计可导出。
 */
@RestController
public class ConflictController {

    private final ConflictRepository conflicts;
    private final ConflictService service;
    private final PageRepository pages;

    public ConflictController(ConflictRepository conflicts, ConflictService service, PageRepository pages) {
        this.conflicts = conflicts;
        this.service = service;
        this.pages = pages;
    }

    @GetMapping("/api/review/conflicts")
    public List<Map<String, Object>> open(@RequestParam(defaultValue = "20") int limit) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (ConflictRepository.Conflict c : conflicts.listOpen(Math.min(Math.max(limit, 1), 100))) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.id());
            m.put("similarity", c.similarity());
            m.put("newPageId", c.newPageId());
            m.put("oldPageId", c.oldPageId());
            m.put("newTitle", pages.findById(c.newPageId()).map(PageRepository.Page::title).orElse("(已删除)"));
            m.put("oldTitle", pages.findById(c.oldPageId()).map(PageRepository.Page::title).orElse("(已删除)"));
            out.add(m);
        }
        return out;
    }

    @PostMapping("/api/conflicts/{id}/resolve")
    public ConflictRepository.Conflict resolve(@PathVariable long id,
                                               @RequestParam String action,
                                               HttpServletRequest request) {
        Object username = request.getAttribute("username");
        String actor = username == null ? "unknown" : String.valueOf(username);
        return service.resolve(id, action, actor);
    }
}
