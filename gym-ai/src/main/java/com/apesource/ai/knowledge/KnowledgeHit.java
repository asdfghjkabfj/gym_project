package com.apesource.ai.knowledge;

/**
 * 知识库检索命中的片段（用于拼装 Prompt，也用于调试接口展示检索结果）。
 */
public record KnowledgeHit(String source, String title, String section, double score, String content) {
}