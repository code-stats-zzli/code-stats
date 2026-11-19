package com.omni.business.assistance.workbench.agent.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 循环守卫：挂在每一轮记录之后，与模型调用完全解耦的"第三只眼"。
 *
 * <p>小模型在长链中容易陷入语义循环——不是精确重复，而是换一种说法反复调用同一个东西。
 * 不能把这种检测交给模型自己反思（反思本身翻倍推理成本，且它的自我判断同样不可靠），
 * 所以在代码里独立判断。</p>
 *
 * <p>四个检测引擎：</p>
 * <table>
 *   <tr><td>Exact Repeat</td><td>同一工具 + 相同参数连续 3 次</td></tr>
 *   <tr><td>Semantic Similarity</td><td>相邻两次意图/输出文本的字符二元组 Jaccard ≥ 0.92，连续 3 次</td></tr>
 *   <tr><td>Oscillation</td><td>A→B→A→B 摆动 3 个完整周期</td></tr>
 *   <tr><td>Budget Velocity</td><td>轮次/时长消耗异常（由调用方把 deadline 一并传入）</td></tr>
 * </table>
 *
 * <p>触发后不再进入下一轮模型调用，直接进入终止输出：
 * 已完成的部分 + 卡住的位置 + 最后一次拒绝/失败原因。让模型"再想想"通常只是循环的延续。</p>
 */
public class AgentLoopGuard {

    private final int exactLimit;
    private final int simConsecutive;
    private final int oscCycles;
    private final double simThreshold;
    private final int maxTurns;

    private final List<String> fingerprints = new ArrayList<>();
    private final List<String> toolSeq = new ArrayList<>();
    private final List<String> texts = new ArrayList<>();
    private int simStreak;
    private String tripped = "";

    public AgentLoopGuard(int maxTurns, int exactLimit, double simThreshold, int simConsecutive, int oscCycles) {
        this.maxTurns = Math.max(1, maxTurns);
        this.exactLimit = Math.max(1, exactLimit);
        this.simThreshold = simThreshold <= 0 ? 0.92 : simThreshold;
        this.simConsecutive = Math.max(1, simConsecutive);
        this.oscCycles = Math.max(1, oscCycles);
    }

    /**
     * 记录一轮动作。
     *
     * @param fingerprint 结构化指纹（工具 + 参数）
     * @param tool        工具名（finish 也记，用于识别摆动）
     * @param text        本轮意图/观测摘要（用于语义相似检测，可为空）
     */
    public void record(String fingerprint, String tool, String text) {
        if (fingerprint != null && !fingerprint.isEmpty()) fingerprints.add(fingerprint);
        if (tool != null && !tool.isEmpty()) toolSeq.add(tool);
        if (text != null && !text.trim().isEmpty()) {
            String t = text.trim();
            if (!texts.isEmpty()) {
                double sim = similarity(texts.get(texts.size() - 1), t);
                if (sim >= simThreshold) simStreak++;
                else simStreak = 0;
            }
            texts.add(t);
        }
        evaluate();
    }

    /** 返回触发的守卫原因；null 表示正常 */
    public String tripped() {
        return tripped.isEmpty() ? null : tripped;
    }

    public boolean exhausted(int turn) {
        return turn > maxTurns;
    }

    private void evaluate() {
        if (!tripped.isEmpty()) return;

        // 1) 精确重复
        if (fingerprints.size() >= exactLimit) {
            String last = fingerprints.get(fingerprints.size() - 1);
            int n = 0;
            for (int i = fingerprints.size() - 1; i >= 0; i--) {
                if (last.equals(fingerprints.get(i))) n++;
                else break;
            }
            if (n >= exactLimit) {
                tripped = "exact_repeat：相同工具与参数连续 " + n + " 次（" + shortFp(last) + "）";
                return;
            }
        }

        // 2) 语义相似（换说法重复同一件事）
        if (simStreak >= simConsecutive - 1 && texts.size() >= simConsecutive) {
            tripped = "semantic_loop：连续 " + (simStreak + 1) + " 次意图高度相似（≥" + simThreshold + "）";
            return;
        }

        // 3) A→B→A→B 震荡（按周期 2 检查最近 2×oscCycles 个动作）
        int need = oscCycles * 2;
        if (oscCycles >= 2 && toolSeq.size() >= need && need >= 4) {
            boolean osc = true;
            for (int i = toolSeq.size() - need; i + 2 < toolSeq.size(); i++) {
                if (!toolSeq.get(i).equals(toolSeq.get(i + 2))) { osc = false; break; }
            }
            String a = toolSeq.get(toolSeq.size() - 1);
            String b = toolSeq.get(toolSeq.size() - 2);
            if (osc && !a.equals(b)) {
                tripped = "oscillation：工具在 " + b + " 与 " + a + " 之间摆动 " + oscCycles + " 个周期";
            }
        }
    }

    /** 字符二元组 Jaccard：对中文短文本足够稳，且不需要额外依赖 */
    public static double similarity(String a, String b) {
        Set<String> sa = bigrams(a);
        Set<String> sb = bigrams(b);
        if (sa.isEmpty() || sb.isEmpty()) return 0;
        Set<String> inter = new HashSet<>(sa);
        inter.retainAll(sb);
        Set<String> union = new LinkedHashSet<>(sa);
        union.addAll(sb);
        return union.isEmpty() ? 0 : (double) inter.size() / union.size();
    }

    private static Set<String> bigrams(String s) {
        Set<String> out = new LinkedHashSet<>();
        String t = s.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        if (t.length() < 2) {
            if (!t.isEmpty()) out.add(t);
            return out;
        }
        for (int i = 0; i + 1 < t.length(); i++) out.add(t.substring(i, i + 2));
        return out;
    }

    private static String shortFp(String fp) {
        return fp.length() > 60 ? fp.substring(0, 60) + "…" : fp;
    }
}
