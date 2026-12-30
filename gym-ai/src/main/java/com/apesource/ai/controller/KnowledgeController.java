package com.apesource.ai.controller;

import com.apesource.ai.common.Result;
import com.apesource.ai.knowledge.KnowledgeBaseService;
import com.apesource.ai.knowledge.KnowledgeEvaluationService;
import com.apesource.ai.knowledge.KnowledgeHit;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 知识库调试接口：用于演示/排查“一个问题召回了哪些片段、相似度多少”。
 * 正式对话仍然统一走 /ai/chat，不会单独暴露检索接口给移动端。
 */
@RestController
@RequestMapping("/ai/knowledge")
public class KnowledgeController {

    private final KnowledgeBaseService knowledgeBaseService;
    private final KnowledgeEvaluationService evaluationService;

    public KnowledgeController(KnowledgeBaseService knowledgeBaseService,
                               KnowledgeEvaluationService evaluationService) {
        this.knowledgeBaseService = knowledgeBaseService;
        this.evaluationService = evaluationService;
    }

    @GetMapping("/status")
    public Result<Map<String, Object>> status() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("ready", knowledgeBaseService.isReady());
        data.put("documents", knowledgeBaseService.getDocumentCount());
        data.put("chunks", knowledgeBaseService.getChunkCount());
        data.put("defaultThreshold", KnowledgeBaseService.DEFAULT_THRESHOLD);
        data.put("contextualFollowUp", true);
        data.put("evalCases", evaluationService.getCaseCount());
        return Result.ok(data);
    }

    /**
     * RAG 量化评测：不调用大模型，只对知识库检索做评测。
     * 例：GET /ai/knowledge/evaluate?threshold=0.52&compare=true
     */
    @GetMapping("/evaluate")
    public Result<Map<String, Object>> evaluate(@RequestParam(value = "threshold", defaultValue = "0.52") double threshold,
                                                @RequestParam(value = "compare", defaultValue = "true") boolean compare) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("current", evaluationService.evaluate(threshold));
        if (compare) {
            data.put("thresholdComparison", evaluationService.compareThresholds(KnowledgeEvaluationService.DEFAULT_THRESHOLDS));
        }
        return Result.ok(data);
    }

    @GetMapping("/search")
    public Result<List<KnowledgeHit>> search(@RequestParam("q") String query,
                                             @RequestParam(value = "context", required = false) String previousQuestion,
                                             @RequestParam(value = "topK", defaultValue = "3") int topK,
                                             @RequestParam(value = "threshold", defaultValue = "0.3") double threshold) {
        if (previousQuestion != null && !previousQuestion.isBlank()) {
            return Result.ok(knowledgeBaseService.searchWithContext(query, previousQuestion, topK, threshold));
        }
        return Result.ok(knowledgeBaseService.search(query, topK, threshold));
    }
}