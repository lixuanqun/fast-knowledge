package com.fk.next.server.kg;

import com.fk.next.server.page.PageRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/**
 * 图谱端点(M1-K):
 *   GET  /api/kg/types                     轻本体类型字典(版本化配置面)
 *   GET  /api/kg/stats                     实体/活跃边/待裁决数
 *   GET  /api/kg/groundings                grounding 待裁决队列
 *   POST /api/kg/groundings/{id}/decide    裁决 {action: NEW|MERGED|IGNORED, mergedTo?}
 *   POST /api/kg/build/{pageId}            手动抽取(转正挂钩之外的补跑)
 */
@RestController
@RequestMapping("/api/kg")
public class KgController {

    private final KgRepository kg;
    private final KgExtractService extract;
    private final PageRepository pages;
    private final com.fk.next.server.space.SpaceService spaces;

    public KgController(KgRepository kg, KgExtractService extract, PageRepository pages,
                        com.fk.next.server.space.SpaceService spaces) {
        this.kg = kg;
        this.extract = extract;
        this.pages = pages;
        this.spaces = spaces;
    }

    @GetMapping("/types")
    public List<Map<String, Object>> types() {
        return kg.types();
    }

    @GetMapping("/stats")
    public Map<String, Object> stats(@RequestParam(defaultValue = "default") String spaceId) {
        return kg.stats(spaceId);
    }

    @GetMapping("/groundings")
    public List<Map<String, Object>> groundings(@RequestParam(defaultValue = "default") String spaceId,
                                                HttpServletRequest request) {
        spaces.requireRead(spaceId, spaces.actor(request));
        return kg.openGroundings(spaceId);
    }

    @PostMapping("/groundings/{id}/decide")
    public Map<String, Object> decide(@PathVariable String id, @RequestBody Map<String, String> body,
                                      HttpServletRequest request) {
        String action = body.getOrDefault("action", "");
        String spaceId = String.valueOf(body.getOrDefault("spaceId", "default"));
        spaces.requireWrite(spaceId, spaces.actor(request));
        List<Map<String, Object>> open = kg.openGroundings(spaceId);
        Map<String, Object> g = open.stream()
                .filter(x -> id.equals(String.valueOf(x.get("ID")))).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "grounding not found/open"));
        String name = String.valueOf(g.get("PROPOSED_NAME"));
        String type = String.valueOf(g.get("TYPE"));
        String blockId = g.get("SOURCE_BLOCK_ID") == null ? null : String.valueOf(g.get("SOURCE_BLOCK_ID"));
        return switch (action) {
            case "NEW" -> {
                String entityId = kg.createEntity(spaceId, name, type, "人工裁决新建", blockId);
                kg.decideGrounding(id, "NEW", entityId);
                yield Map.of("ok", true, "entityId", entityId);
            }
            case "MERGED" -> {
                String target = body.getOrDefault("mergedTo", "");
                if (kg.findEntityByName(spaceId, target) == null) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "merge target entity not found: " + target);
                }
                kg.decideGrounding(id, "MERGED", kg.findEntityByName(spaceId, target));
                yield Map.of("ok", true);
            }
            case "IGNORED" -> {
                kg.decideGrounding(id, "IGNORED", null);
                yield Map.of("ok", true);
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown action: " + action);
        };
    }

    @PostMapping("/build/{pageId}")
    public Map<String, Object> build(@PathVariable String pageId, HttpServletRequest request) {
        PageRepository.Page page = pages.findById(pageId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "page not found"));
        spaces.requireWrite(page.spaceId(), spaces.actor(request));
        extract.extractPage(page);
        return Map.of("ok", true, "stats", kg.stats(page.spaceId()));
    }
}
