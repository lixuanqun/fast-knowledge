package com.fk.next.server.search;

import java.util.ArrayList;
import java.util.List;

/**
 * Markdown 块拆分(M1-D):检索/引用/运营的最小单元(产品方案 §4.1 统一最小单元=块)。
 * 规则:标题行独立成块;表格连续行成块;代码围栏成块;列表连续行成块;其余段落按空行分块。
 * 块 id 持久化在 fk_block(M1 后续把 id 写回 markdown attribute,对齐 spike 块 id 方案)。
 */
public final class BlockSplitter {

    public record Block(int ord, String kind, String contentMd) {}

    public static List<Block> split(String markdown) {
        List<Block> out = new ArrayList<>();
        if (markdown == null || markdown.isBlank()) return out;
        String[] lines = markdown.replace("\r\n", "\n").split("\n", -1);
        StringBuilder buf = new StringBuilder();
        String bufKind = "para";
        boolean inFence = false;

        for (String line : lines) {
            String t = line.strip();
            if (t.startsWith("```")) {
                if (inFence) { // 围栏结束
                    buf.append(line).append('\n');
                    flush(out, buf, "code");
                    inFence = false;
                } else {
                    flush(out, buf, bufKind);
                    buf.append(line).append('\n');
                    inFence = true;
                }
                continue;
            }
            if (inFence) {
                buf.append(line).append('\n');
                continue;
            }
            String kind = kindOf(t);
            boolean sameRun = kind.equals(bufKind) && !kind.equals("heading") && buf.length() > 0;
            if (t.isEmpty()) {
                flush(out, buf, bufKind);
            } else if (buf.length() == 0) {
                bufKind = kind;
                buf.append(line).append('\n');
            } else if (sameRun) {
                buf.append(line).append('\n');
            } else {
                flush(out, buf, bufKind);
                bufKind = kind;
                buf.append(line).append('\n');
            }
        }
        if (inFence) flush(out, buf, "code");
        else flush(out, buf, bufKind);
        return out;
    }

    private static String kindOf(String t) {
        if (t.startsWith("#")) return "heading";
        if (t.startsWith("|")) return "table";
        if (t.startsWith("- ") || t.startsWith("* ") || t.matches("^\\d+[.、)]\\s.*")) return "list";
        return "para";
    }

    private static void flush(List<Block> out, StringBuilder buf, String kind) {
        String content = buf.toString().strip();
        buf.setLength(0);
        if (content.isEmpty()) return;
        if (content.length() > 4000) content = content.substring(0, 4000); // 单块上限(embedding 窗口护栏)
        out.add(new Block(out.size(), kind, content));
    }

    private BlockSplitter() {}
}
