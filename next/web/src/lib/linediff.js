/**
 * 行级 unified diff(M2-F,LCS 动态规划;页面级 markdown 行数规模足够)。
 * 返回 [{type: 'same'|'add'|'del', text}]——审核台区分 AI 产出与人工修改。
 */
export function lineDiff(aText, bText) {
    const a = (aText || '').split('\n');
    const b = (bText || '').split('\n');
    const n = a.length, m = b.length;
    // LCS 表
    const dp = Array.from({ length: n + 1 }, () => new Array(m + 1).fill(0));
    for (let i = n - 1; i >= 0; i--) {
        for (let j = m - 1; j >= 0; j--) {
            dp[i][j] = a[i] === b[j] ? dp[i + 1][j + 1] + 1 : Math.max(dp[i + 1][j], dp[i][j + 1]);
        }
    }
    const out = [];
    let i = 0, j = 0;
    while (i < n && j < m) {
        if (a[i] === b[j]) { out.push({ type: 'same', text: a[i] }); i++; j++; }
        else if (dp[i + 1][j] >= dp[i][j + 1]) { out.push({ type: 'del', text: a[i] }); i++; }
        else { out.push({ type: 'add', text: b[j] }); j++; }
    }
    while (i < n) { out.push({ type: 'del', text: a[i++] }); }
    while (j < m) { out.push({ type: 'add', text: b[j++] }); }
    return out;
}
