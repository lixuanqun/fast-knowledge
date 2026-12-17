package com.fk.next.server.search;

import java.util.ArrayList;
import java.util.List;

/** 文本相似度工具:空白分词 + 中文/字母数字连续段二字 gram(M1-D 关键词路,与 M1-A 过渡方案同源) */
public final class TextSimilarity {

    public static List<String> grams(String q) {
        List<String> out = new ArrayList<>();
        if (q == null) return out;
        for (String tok : q.split("[\\s,，。.;；:：!！?？、/\\\\()（）\\-]+")) {
            String t = tok.strip();
            if (t.length() >= 2 && !t.equals(q)) out.add(t);
        }
        StringBuilder run = new StringBuilder();
        for (char c : q.toCharArray()) {
            if (Character.isLetterOrDigit(c)) {
                run.append(c);
            } else {
                addBigrams(run.toString(), out);
                run.setLength(0);
            }
        }
        addBigrams(run.toString(), out);
        return out;
    }

    private static void addBigrams(String run, List<String> out) {
        for (int i = 0; i + 2 <= run.length(); i++) {
            String g = run.substring(i, i + 2);
            if (!out.contains(g)) out.add(g);
        }
    }

    private TextSimilarity() {}
}
