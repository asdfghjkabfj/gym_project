package com.apesource.ai.knowledge;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * RAG 效果自动评测：
 * - 读取 knowledge/eval/questions.json 评测集（科普正样本 + 业务负样本）
 * - 用与线上一致的 KnowledgeBaseService.search(question, topK, threshold) 跑检索
 * - 计算 Hit@1、Hit@4、MRR、小节命中率、业务问题误注入率、平均检索耗时
 *
 * 说明：评测只验证“检索命中”，不调用 DeepSeek，不产生费用。
 */
@Service
public class KnowledgeEvaluationService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeEvaluationService.class);

    public static final int EVAL_TOP_K = 4;
    public static final List<Double> DEFAULT_THRESHOLDS = List.of(0.45, 0.50, 0.52, 0.55, 0.60);

    private final KnowledgeBaseService knowledgeBaseService;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final PathMatchingResourcePatternResolver resourceResolver = new PathMatchingResourcePatternResolver();

    private List<KnowledgeEvalCase> cases = List.of();

    public KnowledgeEvaluationService(KnowledgeBaseService knowledgeBaseService) {
        this.knowledgeBaseService = knowledgeBaseService;
    }

    @PostConstruct
    public void loadCases() {
        try {
            Resource[] resources = resourceResolver.getResources("classpath*:knowledge/eval/questions.json");
            List<KnowledgeEvalCase> loaded = new ArrayList<>();
            for (Resource resource : resources) {
                String json = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                List<KnowledgeEvalCase> parsed = objectMapper.readValue(json, new TypeReference<List<KnowledgeEvalCase>>() {});
                if (parsed != null) {
                    loaded.addAll(parsed);
                }
            }
            this.cases = loaded;
            long positive = loaded.stream().filter(KnowledgeEvalCase::isExpectHit).count();
            log.info("RAG 评测集加载完成：{} 条（正样本 {} 条，负样本 {} 条）",
                    loaded.size(), positive, loaded.size() - positive);
        } catch (Exception e) {
            log.error("RAG 评测集加载失败，/ai/knowledge/evaluate 将不可用", e);
            this.cases = List.of();
        }
    }

    public int getCaseCount() {
        return cases.size();
    }

    /**
     * 按给定相似度阈值跑一遍评测集。
     */
    public Map<String, Object> evaluate(double threshold) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("threshold", threshold);
        result.put("topK", EVAL_TOP_K);
        result.put("totalCases", cases.size());
        if (cases.isEmpty()) {
            result.put("error", "评测集为空");
            return result;
        }

        int positiveCount = 0;
        int negativeCount = 0;
        int hitAt1 = 0;
        int hitAt4 = 0;
        int sectionHitAt1 = 0;
        int sectionHitAt4 = 0;
        double reciprocalRankSum = 0.0;
        int negativeEvaluated = 0;
        int falseInjections = 0;
        long totalLatencyNanos = 0L;
        double hitScoreSum = 0.0;
        int hitScoreCount = 0;
        List<Map<String, Object>> misses = new ArrayList<>();
        List<Map<String, Object>> falseInjectionCases = new ArrayList<>();

        for (KnowledgeEvalCase c : cases) {
            long start = System.nanoTime();
            List<KnowledgeHit> hits = knowledgeBaseService.search(c.getQuestion(), EVAL_TOP_K, threshold);
            totalLatencyNanos += System.nanoTime() - start;

            if (c.isExpectHit()) {
                positiveCount++;
                int firstTitleRank = -1;
                int firstSectionRank = -1;
                for (int i = 0; i < hits.size(); i++) {
                    KnowledgeHit h = hits.get(i);
                    boolean titleOk = c.getExpectedTitle().equals(h.title());
                    if (titleOk && firstTitleRank < 0) {
                        firstTitleRank = i + 1;
                        hitScoreSum += h.score();
                        hitScoreCount++;
                    }
                    boolean sectionExpected = StringUtils.hasText(c.getExpectedSection());
                    boolean sectionOk = titleOk && (!sectionExpected || c.getExpectedSection().equals(h.section()));
                    if (sectionOk && firstSectionRank < 0) {
                        firstSectionRank = i + 1;
                    }
                }
                if (firstTitleRank == 1) {
                    hitAt1++;
                }
                if (firstTitleRank > 0 && firstTitleRank <= EVAL_TOP_K) {
                    hitAt4++;
                    reciprocalRankSum += 1.0 / firstTitleRank;
                }
                if (firstSectionRank == 1) {
                    sectionHitAt1++;
                }
                if (firstSectionRank > 0 && firstSectionRank <= EVAL_TOP_K) {
                    sectionHitAt4++;
                }
                if (firstTitleRank < 0) {
                    Map<String, Object> miss = new LinkedHashMap<>();
                    miss.put("id", c.getId());
                    miss.put("question", c.getQuestion());
                    miss.put("expected", c.getExpectedTitle() + (StringUtils.hasText(c.getExpectedSection()) ? " / " + c.getExpectedSection() : ""));
                    miss.put("topHits", hits.stream().map(h -> h.title() + " / " + h.section() + ":" + h.score()).toList());
                    misses.add(miss);
                }
            } else {
                negativeCount++;
                negativeEvaluated++;
                if (!hits.isEmpty()) {
                    falseInjections++;
                    Map<String, Object> bad = new LinkedHashMap<>();
                    bad.put("id", c.getId());
                    bad.put("question", c.getQuestion());
                    bad.put("injectedHits", hits.stream().map(h -> h.title() + " / " + h.section() + ":" + h.score()).toList());
                    falseInjectionCases.add(bad);
                }
            }
        }

        result.put("positiveCount", positiveCount);
        result.put("negativeCount", negativeCount);
        result.put("hitAt1", ratio(hitAt1, positiveCount));
        result.put("hitAt4", ratio(hitAt4, positiveCount));
        result.put("mrr", round(positiveCount == 0 ? 0.0 : reciprocalRankSum / positiveCount));
        result.put("sectionHitAt1", ratio(sectionHitAt1, positiveCount));
        result.put("sectionHitAt4", ratio(sectionHitAt4, positiveCount));
        result.put("hitAt1Count", hitAt1);
        result.put("hitAt4Count", hitAt4);
        result.put("falseInjectionCount", falseInjections);
        result.put("falseInjectionRate", ratio(falseInjections, negativeEvaluated));
        result.put("avgHitScore", round(hitScoreCount == 0 ? 0.0 : hitScoreSum / hitScoreCount));
        result.put("avgLatencyMs", round(totalLatencyNanos / 1_000_000.0 / cases.size()));
        result.put("misses", misses);
        result.put("falseInjectionCases", falseInjectionCases);
        return result;
    }

    /**
     * 对比多个阈值的命中率与业务问题误注入率，用于校准 DEFAULT_THRESHOLD。
     */
    public List<Map<String, Object>> compareThresholds(List<Double> thresholds) {
        List<Double> use = (thresholds == null || thresholds.isEmpty()) ? DEFAULT_THRESHOLDS : thresholds;
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Double t : use) {
            Map<String, Object> full = evaluate(t);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("threshold", t);
            row.put("hitAt1", full.get("hitAt1"));
            row.put("hitAt4", full.get("hitAt4"));
            row.put("mrr", full.get("mrr"));
            row.put("sectionHitAt4", full.get("sectionHitAt4"));
            row.put("falseInjectionRate", full.get("falseInjectionRate"));
            row.put("avgHitScore", full.get("avgHitScore"));
            row.put("avgLatencyMs", full.get("avgLatencyMs"));
            rows.add(row);
        }
        return rows;
    }

    private double ratio(int numerator, int denominator) {
        return round(denominator == 0 ? 0.0 : (double) numerator / denominator);
    }

    private double round(double value) {
        return Math.round(value * 10000.0) / 10000.0;
    }
}