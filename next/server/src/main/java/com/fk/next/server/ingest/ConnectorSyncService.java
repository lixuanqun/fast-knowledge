package com.fk.next.server.ingest;

import com.fk.next.server.admin.ConfigService;
import com.fk.next.server.draft.DraftService;
import com.fk.next.server.page.PageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * OA/网盘目录同步连接器(M3):定时扫描挂载目录(connector.dir,深度≤3)的支持格式文件,
 * 新增/变更(size+mtime)→ 解析 → AI 起草 DRAFT 候选(人审核转正,同导入主路径)。
 * 状态表 fk_connector_sync 以相对路径为键;失败留 error 不阻断其余文件。
 * 配置:connector.enabled / connector.dir / connector.interval-minutes(默认 30)+ 手动触发端点。
 * 企业网盘/OA 的 API 直连(需凭证)在此挂载面之上另行适配,本连接器覆盖"挂载即同步"形态。
 */
@Service
public class ConnectorSyncService {

    private static final Logger log = LoggerFactory.getLogger(ConnectorSyncService.class);
    private static final Set<String> EXT = Set.of("txt", "md", "html", "htm", "pdf", "docx", "pptx", "xlsx");
    private static final int MAX_DEPTH = 3;

    private final ConfigService config;
    private final FileParseService parser;
    private final DraftService drafts;
    private final JdbcTemplate jdbc;

    public ConnectorSyncService(ConfigService config, FileParseService parser,
                                DraftService drafts, JdbcTemplate jdbc) {
        this.config = config;
        this.parser = parser;
        this.drafts = drafts;
        this.jdbc = jdbc;
    }

    public boolean enabled() {
        return "true".equalsIgnoreCase(config.get("connector.enabled")) && !config.get("connector.dir").isBlank();
    }

    private volatile long lastRun = 0;

    @Scheduled(initialDelay = 120_000, fixedDelay = 60_000)
    public void scheduled() {
        if (!enabled()) return;
        long now = System.currentTimeMillis();
        if (now - lastRun < intervalMinutes() * 60_000) return;
        lastRun = now;
        try {
            sync();
        } catch (Exception e) {
            log.error("[connector] scheduled sync failed", e);
        }
    }

    private long intervalMinutes() {
        try {
            String v = config.get("connector.interval-minutes");
            return v.isEmpty() ? 30 : Long.parseLong(v);
        } catch (NumberFormatException e) {
            return 30;
        }
    }

    /** 全量扫描一遍;返回本次新建草稿数 */
    public synchronized int sync() {
        Path root = Path.of(config.get("connector.dir"));
        if (!Files.isDirectory(root)) {
            throw new IllegalArgumentException("connector.dir 不是目录: " + root);
        }
        int drafted = 0;
        List<Path> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root, MAX_DEPTH)) {
            walk.filter(Files::isRegularFile)
                .filter(p -> EXT.contains(ext(p.getFileName().toString())))
                .forEach(files::add);
        } catch (IOException e) {
            throw new IllegalStateException("目录遍历失败: " + e.getMessage(), e);
        }
        for (Path f : files) {
            String rel = root.relativize(f).toString().replace('\\', '/');
            try {
                long size = Files.size(f);
                long mtime = Files.getLastModifiedTime(f).toMillis();
                List<Map<String, Object>> rows = jdbc.queryForList(
                        "SELECT size_bytes, mtime FROM fk_connector_sync WHERE rel_path = ?", rel);
                if (!rows.isEmpty()
                        && ((Number) rows.get(0).get("size_bytes")).longValue() == size
                        && ((Number) rows.get(0).get("mtime")).longValue() == mtime) {
                    continue; // 未变更
                }
                String text = parser.parse(f.getFileName().toString(), Files.readAllBytes(f));
                String topic = fileNameNoExt(f.getFileName().toString());
                PageRepository.Page page = drafts.draftBlocking(topic, text, null, "default");
                jdbc.update("MERGE INTO fk_connector_sync (rel_path, size_bytes, mtime, page_id, status, error, updated_at) "
                                + "KEY(rel_path) VALUES (?,?,?,?, 'SYNCED', NULL, CURRENT_TIMESTAMP)",
                        rel, size, mtime, page == null ? null : page.id());
                if (page != null) drafted++;
            } catch (Exception e) {
                log.warn("[connector] sync failed for {}: {}", rel, e.getMessage());
                jdbc.update("MERGE INTO fk_connector_sync (rel_path, size_bytes, mtime, page_id, status, error, updated_at) "
                                + "KEY(rel_path) VALUES (?,?,?,NULL,'FAILED',?,CURRENT_TIMESTAMP)",
                        rel, safeSize(f), safeMtime(f), String.valueOf(e.getMessage()));
            }
        }
        log.info("[connector] sync done: {} files scanned, {} drafted", files.size(), drafted);
        return drafted;
    }

    public List<Map<String, Object>> status() {
        return jdbc.queryForList("SELECT rel_path, size_bytes, mtime, page_id, status, error, updated_at "
                + "FROM fk_connector_sync ORDER BY updated_at DESC LIMIT 100");
    }

    private long safeSize(Path p) {
        try { return Files.size(p); } catch (IOException e) { return -1; }
    }

    private long safeMtime(Path p) {
        try { return Files.getLastModifiedTime(p).toMillis(); } catch (IOException e) { return -1; }
    }

    private String ext(String name) {
        int i = name.lastIndexOf('.');
        return i < 0 ? "" : name.substring(i + 1).toLowerCase();
    }

    private String fileNameNoExt(String name) {
        int i = name.lastIndexOf('.');
        String t = i > 0 ? name.substring(0, i) : name;
        return t.length() > 200 ? t.substring(0, 200) : t;
    }
}
