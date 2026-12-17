package com.fk.next.server.ingest;

import com.fk.next.server.space.SpaceService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 连接器端点(M3):POST /api/connectors/sync 手动触发;GET /api/connectors/status 同步状态 */
@RestController
@RequestMapping("/api/connectors")
public class ConnectorController {

    private final ConnectorSyncService sync;
    private final SpaceService spaces;

    public ConnectorController(ConnectorSyncService sync, SpaceService spaces) {
        this.sync = sync;
        this.spaces = spaces;
    }

    @PostMapping("/sync")
    public Map<String, Object> syncNow(HttpServletRequest request) {
        spaces.requireWrite("default", spaces.actor(request));
        try {
            return Map.of("drafted", sync.sync());
        } catch (IllegalArgumentException e) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @GetMapping("/status")
    public List<Map<String, Object>> status(HttpServletRequest request) {
        spaces.requireRead("default", spaces.actor(request));
        return sync.status();
    }
}
