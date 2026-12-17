package com.fk.next.server.page;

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

/** 页面 CRUD（M0：markdown 全文读写） */
@RestController
@RequestMapping("/api/pages")
public class PageController {

    private final PageRepository pages;

    public PageController(PageRepository pages) {
        this.pages = pages;
    }

    public record PageInput(String title, String contentMd, String spaceId) {}

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(defaultValue = "default") String spaceId,
                                          @RequestParam(required = false) String status) {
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
    public PageRepository.Page create(@RequestBody PageInput in) {
        return pages.create(in.spaceId() == null ? "default" : in.spaceId(),
                in.title(), in.contentMd());
    }

    @GetMapping("/{id}")
    public ResponseEntity<PageRepository.Page> get(@PathVariable String id) {
        return pages.findById(id).map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/{id}")
    public ResponseEntity<PageRepository.Page> save(@PathVariable String id, @RequestBody PageInput in) {
        return pages.findById(id)
                .map(p -> {
                    pages.updateContent(id, in.title(), in.contentMd());
                    return ResponseEntity.ok(pages.findById(id).orElseThrow());
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable String id) {
        return Map.of("deleted", pages.delete(id) > 0);
    }
}
