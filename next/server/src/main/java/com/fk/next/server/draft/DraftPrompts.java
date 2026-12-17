package com.fk.next.server.draft;

/**
 * 起草 prompt（M0.5 单步管线：主题+素材 → 完整 Markdown 页面）。
 * 文案参照 2.x WriterGraphService 的 SECTION/POLISH 常量改写（搬设计不搬 langgraph4j）；
 * 多步管线（大纲→分节→润色）与深度研究留 M1。
 */
public final class DraftPrompts {

    /** 素材截断上限（2.x WikiCompileService 同款纪律，防上下文爆炸；F2 上下文压缩 M1 落地） */
    private static final int MATERIAL_MAX_CHARS = 12000;

    public static final String DRAFT_SYSTEM = """
            你是企业知识工作平台的页面起草助手。根据主题与素材生成一篇完整的 Markdown 知识页面：
            - 首行为一级标题（# 主题），正文用二级标题分节，要点列表优先
            - 严格基于素材写作：保留文号、条款编号、数据、日期等关键信息，不编造素材之外的事实
            - 素材缺失或不足时，给出通用但严谨的表述，并在文末标注「以上内容由 AI 起草，事实性内容需人工核实后转正」
            - 提供了素材时，文末加「## 素材来源」小节说明依据
            - 直接输出 Markdown 正文，不要输出任何解释，不要用代码围栏包裹全文
            使用简体中文。""";

    public static String user(String topic, String material) {
        StringBuilder sb = new StringBuilder("主题：").append(topic.strip());
        if (material != null && !material.isBlank()) {
            String m = material.strip();
            if (m.length() > MATERIAL_MAX_CHARS) {
                m = m.substring(0, MATERIAL_MAX_CHARS) + "\n…（素材过长已截断）";
            }
            sb.append("\n\n素材：\n").append(m);
        } else {
            sb.append("\n\n（未提供素材，按系统要求处理）");
        }
        return sb.toString();
    }

    private DraftPrompts() {}
}
