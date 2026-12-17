package com.fk.next.server.draft;

import com.fk.next.server.page.PageRepository;
import com.fk.next.server.port.AgentPort;
import com.fk.next.server.web.SseProtocol;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.util.Map;

/**
 * AI 起草管线（M0.5,战略指令 §4.2-2:知识生产主路径 = AI 起草 → 人审核转正）。
 *
 * 纪律搬 2.x WikiCompileService:
 *  - LLM 调用在事务外,DB 写入短事务(落 DRAFT 页 + 任务 DONE)
 *  - 任务表观测成败(fk_draft_task),失败留 error
 *  - AI 产出全溯源:ai_draft_md 快照与 content_md 同存(验收原则 2)
 *
 * 流式走既有 AgentPort(防腐层零改动),sessionId 命名空间 "draft-{taskId}"
 * 由 AgentSessionManager 路由到 page-drafter 模板(无工具、低 maxIters、每任务独立实例=F4)。
 */
@Service
public class DraftService {

    private static final Logger log = LoggerFactory.getLogger(DraftService.class);
    private static final int TITLE_MAX = 200;
    private static final int SOURCE_SUMMARY_MAX = 480;

    private final AgentPort agentPort;
    private final PageRepository pages;
    private final DraftTaskRepository tasks;
    private final com.fk.next.server.notify.NotificationService notifications;

    public DraftService(AgentPort agentPort, PageRepository pages, DraftTaskRepository tasks,
                        com.fk.next.server.notify.NotificationService notifications) {
        this.agentPort = agentPort;
        this.pages = pages;
        this.tasks = tasks;
        this.notifications = notifications;
    }

    /** 起草一个页面候选:SSE 流推进度,成功时补发 draft_saved 事件(含 pageId) */
    public Flux<String> draft(String topic, String material) {
        return draft(topic, material, "default");
    }

    public Flux<String> draft(String topic, String material, String spaceId) {
        String cleanTopic = requireTopic(topic);
        String space = spaceId == null || spaceId.isBlank() ? "default" : spaceId;
        String taskId = tasks.create(cleanTopic);
        tasks.markGenerating(taskId);
        String sessionId = "draft-" + taskId;

        Sinks.Many<String> sink = Sinks.many().unicast().onBackpressureBuffer();
        StringBuilder answer = new StringBuilder();

        agentPort.ask(sessionId, DraftPrompts.user(cleanTopic, material), event -> {
            String payload = SseProtocol.render(event);
            if (payload != null) {
                sink.tryEmitNext(payload);
            }
            switch (event.type()) {
                case TEXT_DONE -> {
                    if (event.text() != null) {
                        answer.setLength(0);
                        answer.append(event.text());
                    }
                }
                case RUN_FINISHED -> {
                    try {
                        String md = answer.toString().strip();
                        if (md.isEmpty()) {
                            tasks.markFailed(taskId, "empty draft");
                            sink.tryEmitNext("ERROR: 起草结果为空");
                        } else {
                            // LLM 已结束,以下为短事务 DB 写入
                            PageRepository.Page page = pages.createAiDraft(
                                    space, titleOf(cleanTopic, md), md, md, sourceSummary(cleanTopic, material));
                            notifications.notify("DRAFT_READY", "AI 起草「" + page.title() + "」待审核");
                            tasks.markDone(taskId, page.id());
                            sink.tryEmitNext(SseProtocol.event("draft_saved", null,
                                    Map.of("pageId", page.id(), "taskId", taskId, "title", page.title())));
                        }
                    } catch (Exception e) {
                        log.error("[draft {}] save failed", taskId, e);
                        tasks.markFailed(taskId, String.valueOf(e.getMessage()));
                        sink.tryEmitNext("ERROR: 草稿落库失败 " + e.getMessage());
                    } finally {
                        agentPort.closeSession(sessionId);
                        sink.tryEmitComplete();
                    }
                }
                case RUN_ERROR -> {
                    tasks.markFailed(taskId, event.text());
                    agentPort.closeSession(sessionId);
                    sink.tryEmitComplete();
                }
                default -> { }
            }
        });
        return sink.asFlux();
    }

    /** 阻塞式起草(巡检/批处理用):runBlocking 取全文后短事务落库,返回草稿页 */
    public PageRepository.Page draftBlocking(String topic, String material) {
        return draftBlocking(topic, material, null, "default");
    }

    /** 阻塞式起草(带源文件溯源:M1-B 导入文档 → 草稿可追到 fk_file) */
    public PageRepository.Page draftBlocking(String topic, String material, String sourceFileId) {
        return draftBlocking(topic, material, sourceFileId, "default");
    }

    public PageRepository.Page draftBlocking(String topic, String material, String sourceFileId, String spaceId) {
        String cleanTopic = requireTopic(topic);
        String space = spaceId == null || spaceId.isBlank() ? "default" : spaceId;
        String taskId = tasks.create(cleanTopic);
        tasks.markGenerating(taskId);
        try {
            String md = agentPort.runBlocking("draft-" + taskId, DraftPrompts.user(cleanTopic, material));
            if (md.isEmpty()) {
                tasks.markFailed(taskId, "empty draft");
                return null;
            }
            PageRepository.Page page = pages.createAiDraft(
                    space, titleOf(cleanTopic, md), md, md,
                    sourceSummary(cleanTopic, material), sourceFileId);
            notifications.notify("DRAFT_READY", "AI 起草「" + page.title() + "」待审核");
            tasks.markDone(taskId, page.id());
            return page;
        } catch (Exception e) {
            log.error("[draft {}] blocking run failed", taskId, e);
            tasks.markFailed(taskId, String.valueOf(e.getMessage()));
            return null;
        }
    }

    /** 草稿落库(DRAFT + AI 快照),SSE 与阻塞两条路径共用 */
    public PageRepository.Page saveDraft(String topic, String md, String sourceSummary) {
        PageRepository.Page page = pages.createAiDraft("default", titleOf(topic, md), md, md, sourceSummary);
        notifications.notify("DRAFT_READY", "AI 起草「" + page.title() + "」待审核");
        return page;
    }

    private String requireTopic(String topic) {
        String t = topic == null ? "" : topic.strip();
        if (t.isEmpty()) {
            throw new IllegalArgumentException("topic is required");
        }
        return t;
    }

    /** 标题:主题优先;主题过长时截断(页面标题列 255) */
    private String titleOf(String topic, String md) {
        String t = topic.length() > TITLE_MAX ? topic.substring(0, TITLE_MAX) : topic;
        return t.isBlank() ? md.substring(0, Math.min(md.length(), 40)) : t;
    }

    private String sourceSummary(String topic, String material) {
        String base = "主题: " + topic
                + (material == null || material.isBlank() ? "(无素材,AI 按通用知识起草)" : "(含素材 " + material.strip().length() + " 字)");
        return base.length() > SOURCE_SUMMARY_MAX ? base.substring(0, SOURCE_SUMMARY_MAX) : base;
    }
}
