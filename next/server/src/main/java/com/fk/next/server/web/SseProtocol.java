package com.fk.next.server.web;

import com.fk.next.server.port.AgentPort;

import java.util.Map;

/**
 * M0 私有 SSE 协议渲染（前端 api/qa.js 解析同一套语义；M1 起切 /agui/run 标准 AG-UI 协议）。
 * 从 QaController 提取为共享工具：问答与起草两条流复用同一事件线格式。
 *
 * 帧类型：裸文本 delta / {"type":"...",...} 结构事件 / "\n[RESULT] 全文" / "ERROR: msg"
 */
public final class SseProtocol {

    /** 事件 → SSE 行（JSON 化，字段与 AgentStreamEvent 对齐） */
    public static String render(AgentPort.AgentStreamEvent ev) {
        return switch (ev.type()) {
            case RUN_STARTED -> event("run_started", ev.runId(), null);
            case TEXT_DELTA -> ev.delta();
            case TEXT_DONE -> "\n[RESULT] " + ev.text();
            case CONFIRM_REQUIRED -> event("confirm_required", ev.runId(), ev.confirm() != null
                    ? Map.of("confirmId", ev.confirm().confirmId(), "tool", ev.confirm().toolName())
                    : null);
            case RUN_FINISHED -> event("run_finished", ev.runId(), null);
            case RUN_ERROR -> "ERROR: " + ev.text();
            case TOOL_CALL_STARTED -> event("tool_call_started", ev.runId(), ev.toolCall() != null
                    ? Map.of("toolCallId", ev.toolCall().toolCallId(), "tool", ev.toolCall().toolName())
                    : null);
            case TOOL_CALL_DONE -> event("tool_call_done", ev.runId(), ev.toolCall() != null
                    ? Map.of("toolCallId", ev.toolCall().toolCallId(), "tool", ev.toolCall().toolName(),
                             "result", ev.toolCall().resultPreview() == null ? "" : ev.toolCall().resultPreview())
                    : null);
            case REFS -> "{\"type\":\"refs\",\"runId\":\"" + (ev.runId() == null ? "" : ev.runId())
                    + "\",\"data\":" + (ev.text() == null ? "[]" : ev.text()) + "}";
        };
    }

    public static String event(String type, String runId, Object data) {
        String json = data == null ? "" : ",\"data\":" + toJson(data);
        return "{\"type\":\"" + type + "\",\"runId\":\"" + (runId == null ? "" : runId) + "\"" + json + "}";
    }

    /** data 为 Map 时的最小 JSON 序列化（值为字符串/数字，无嵌套需求） */
    private static String toJson(Object data) {
        if (data instanceof Map<?, ?> map) {
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (!first) sb.append(",");
                first = false;
                sb.append("\"").append(e.getKey()).append("\":");
                Object v = e.getValue();
                if (v instanceof Number n) {
                    sb.append(n);
                } else {
                    sb.append("\"").append(String.valueOf(v).replace("\\", "\\\\").replace("\"", "\\\"")).append("\"");
                }
            }
            return sb.append("}").toString();
        }
        return "\"" + String.valueOf(data).replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private SseProtocol() {}
}
