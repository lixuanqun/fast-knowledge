package com.fk.next.server.search;

import com.fk.next.server.page.PageRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 检索运维端点(M1-D):
 *   POST /api/search/reindex  全量重建块索引(存量页/嵌入配置变更后)
 *   GET  /api/search?q=       检索调试面(混合检索直出,前端引用预览复用)
 */
@RestController
@RequestMapping("/api/search")
public class SearchController {

    private final SearchService search;
    private final PageRepository pages;

    public SearchController(SearchService search, PageRepository pages) {
        this.search = search;
        this.pages = pages;
    }

    @PostMapping("/reindex")
    public Map<String, Object> reindex() {
        int pageCount = 0, blockCount = 0;
        for (PageRepository.Page p : pages.listAllByStatus(PageRepository.STATUS_PUBLISHED)) {
            blockCount += search.reindexPage(p);
            pageCount++;
        }
        search.reload();
        return Map.of("pages", pageCount, "blocks", blockCount, "embedding", embeddingState());
    }

    @GetMapping
    public List<SearchService.Hit> query(@RequestParam String q,
                                         @RequestParam(defaultValue = "5") int topK,
                                         @RequestParam(defaultValue = "default") String spaceId) {
        return search.search(q, Math.min(Math.max(topK, 1), 20), spaceId);
    }

    private String embeddingState() {
        return search.embeddingOn() ? "on" : "off";
    }
}
