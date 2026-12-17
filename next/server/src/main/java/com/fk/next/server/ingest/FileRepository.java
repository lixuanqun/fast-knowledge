package com.fk.next.server.ingest;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/**
 * 导入文档资产仓储(fk_file,M1-B)。
 * parsed_text 留存解析产物(溯源 + 可重跑;2.x"解析产物存 OSS"的单机等价物),
 * draft_page_id 关联自动起草的候选页(AI 产出全溯源:草稿可追到源文件)。
 */
@Repository
public class FileRepository {

    private final JdbcTemplate jdbc;

    public FileRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public String create(String name, String mime, long sizeBytes) {
        String id = "fl-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        jdbc.update("INSERT INTO fk_file (id, name, mime, size_bytes) VALUES (?,?,?,?)",
                id, name, mime, sizeBytes);
        return id;
    }

    public void markParsed(String id, String parsedText) {
        jdbc.update("UPDATE fk_file SET parse_status = 'PARSED', parsed_text = ? WHERE id = ?",
                parsedText, id);
    }

    public void markFailed(String id, String error) {
        jdbc.update("UPDATE fk_file SET parse_status = 'FAILED', parse_error = ? WHERE id = ?",
                error == null ? null : (error.length() > 500 ? error.substring(0, 500) : error), id);
    }

    public void setDraftPage(String id, String pageId) {
        jdbc.update("UPDATE fk_file SET draft_page_id = ? WHERE id = ?", pageId, id);
    }

    /** 全量导出用（M1-C）：含解析产物 */
    public java.util.List<java.util.Map<String, Object>> listAll() {
        return jdbc.queryForList(
                "SELECT id, name, mime, size_bytes, parsed_text, parse_status, draft_page_id, created_at "
                        + "FROM fk_file ORDER BY id");
    }
}
