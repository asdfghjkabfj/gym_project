package com.apesource.ai.config;

import com.apesource.ai.knowledge.OnnxBgeEmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;

/**
 * 本地中文向量模型配置：给 RAG 知识库提供 EmbeddingModel，离线可用，不需要单独的 API Key。
 */
@Configuration
public class LocalEmbeddingConfiguration {

    @Bean(destroyMethod = "close")
    public OnnxBgeEmbeddingModel embeddingModel(
            @Value("${gym.ai.embedding.model-uri:classpath:/onnx/model.onnx}") Resource modelResource,
            @Value("${gym.ai.embedding.tokenizer-uri:classpath:/onnx/tokenizer.json}") Resource tokenizerResource)
            throws Exception {
        return new OnnxBgeEmbeddingModel(modelResource, tokenizerResource);
    }
}