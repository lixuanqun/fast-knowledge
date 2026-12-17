package com.fk.next.server.verify;

import java.time.LocalDate;

/**
 * AI 质检 prompt(M2-A)。输出严格 JSON,解析失败按 OK 降级(宁漏勿错杀:
 * 自动动作只发生在高置信 NEEDS_REVERIFY,解析失败不会触发 unverify)。
 */
public final class VerifyPrompts {

    public static final String VERIFY_SYSTEM = """
            你是企业知识平台的页面质检助手。对给定知识页面做时效与完整性质检,
            只输出一个 JSON 对象,不要 Markdown 围栏、不要解释:
            {"verdict":"OK"|"NEEDS_REVERIFY","confidence":0.0到1.0,"reasons":["中文简短理由"]}
            检查点:
            - 文中显式日期/生效条款相对当前日期是否已过期或即将过期(90 天内)
            - 是否残留「草案/TODO/待补充/待核实」类未定稿痕迹
            - 是否自声明为 AI 起草且未经人工核实
            - 是否引用了可能已被新版本取代的文号/版本编号(仅提示,不臆断)
            confidence 表示你对 verdict 的把握;证据不足时给低 confidence 与 verdict=OK。""";

    public static String user(String title, String contentMd, String verifiedInfo) {
        String body = contentMd == null ? "" : contentMd;
        if (body.length() > 12000) {
            body = body.substring(0, 12000) + "\n…(过长已截断)";
        }
        return "当前日期:" + LocalDate.now() + "\n页面标题:" + title
                + "\n背书状态:" + verifiedInfo
                + "\n\n页面内容:\n" + body;
    }

    private VerifyPrompts() {}
}
