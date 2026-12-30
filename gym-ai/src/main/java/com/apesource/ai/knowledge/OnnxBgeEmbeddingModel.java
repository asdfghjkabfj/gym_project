package com.apesource.ai.knowledge;

import ai.djl.huggingface.tokenizers.Encoding;
import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.AbstractEmbeddingModel;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 本地中文向量模型（BAAI/bge-small-zh-v1.5，int8 ONNX）的 EmbeddingModel 实现。
 *
 * 为什么不用 Spring AI 自带的 TransformersEmbeddingModel：
 * 1. 它内部通过 DJL NDManager 做均值池化，缺省会拉 PyTorch 本地库且和 ONNX Runtime 有环境冲突；
 * 2. 我们只需要“分词 -> ONNX 推理 -> attention mask 均值池化 -> L2 归一化”，自己写 100 多行更轻、更可控；
 * 3. 完全离线，不依赖额外的 embedding API Key。
 */
public class OnnxBgeEmbeddingModel extends AbstractEmbeddingModel {

    private static final Logger log = LoggerFactory.getLogger(OnnxBgeEmbeddingModel.class);
    private static final int MAX_LENGTH = 512;

    private final OrtEnvironment environment;
    private final OrtSession session;
    private final HuggingFaceTokenizer tokenizer;
    private final int dimensions;
    private final boolean hasTokenTypeIds;

    public OnnxBgeEmbeddingModel(Resource modelResource, Resource tokenizerResource) throws Exception {
        this.environment = OrtEnvironment.getEnvironment();

        byte[] modelBytes;
        try (InputStream in = modelResource.getInputStream()) {
            modelBytes = in.readAllBytes();
        }
        OrtSession.SessionOptions options = new OrtSession.SessionOptions();
        options.setIntraOpNumThreads(Math.max(2, Runtime.getRuntime().availableProcessors() / 2));
        this.session = environment.createSession(modelBytes, options);
        options.close();

        this.hasTokenTypeIds = session.getInputNames().contains("token_type_ids");
        Map<String, String> tokenizerOptions = new HashMap<>();
        tokenizerOptions.put("padding", "false");
        tokenizerOptions.put("truncation", "true");
        tokenizerOptions.put("maxLength", String.valueOf(MAX_LENGTH));
        try (InputStream in = tokenizerResource.getInputStream()) {
            this.tokenizer = HuggingFaceTokenizer.newInstance(in, tokenizerOptions);
        }
        this.dimensions = resolveDimensions();
        log.info("本地 BGE 向量模型加载完成：维度={}，输入={}，输出={}",
                dimensions, session.getInputNames(), session.getOutputNames());
    }

    @Override
    public synchronized float[] embed(Document document) {
        return embedText(document.getText());
    }

    @Override
    public synchronized float[] embed(String text) {
        return embedText(text);
    }

    @Override
    public synchronized EmbeddingResponse call(EmbeddingRequest request) {
        List<Embedding> results = new ArrayList<>();
        List<String> inputs = request.getInstructions();
        for (int i = 0; i < inputs.size(); i++) {
            results.add(new Embedding(embedText(inputs.get(i)), i));
        }
        return new EmbeddingResponse(results);
    }

    @Override
    public int dimensions() {
        return dimensions;
    }

    public void close() {
        try {
            session.close();
        } catch (Exception e) {
            log.warn("关闭 ONNX session 失败", e);
        }
        try {
            tokenizer.close();
        } catch (Exception e) {
            log.warn("关闭 tokenizer 失败", e);
        }
    }

    private float[] embedText(String text) {
        String input = text == null ? "" : text.trim();
        Encoding encoding = tokenizer.encode(input);
        long[] ids = encoding.getIds();
        long[] mask = encoding.getAttentionMask();
        if (ids == null || ids.length == 0) {
            ids = new long[]{101, 102};
            mask = new long[]{1, 1};
        }

        Map<String, OnnxTensor> inputs = new HashMap<>();
        try {
            inputs.put("input_ids", OnnxTensor.createTensor(environment, new long[][]{ids}));
            inputs.put("attention_mask", OnnxTensor.createTensor(environment, new long[][]{mask}));
            if (hasTokenTypeIds) {
                long[] typeIds = encoding.getTypeIds();
                if (typeIds == null || typeIds.length != ids.length) {
                    typeIds = new long[ids.length];
                }
                inputs.put("token_type_ids", OnnxTensor.createTensor(environment, new long[][]{typeIds}));
            }
            try (OrtSession.Result result = session.run(inputs)) {
                Object value = result.get(0).getValue();
                float[][][] hidden = (float[][][]) value;
                return meanPoolAndNormalize(hidden[0], mask);
            }
        } catch (Exception e) {
            throw new IllegalStateException("本地向量化失败：" + e.getMessage(), e);
        } finally {
            inputs.values().forEach(t -> {
                try {
                    t.close();
                } catch (Exception ignored) {
                }
            });
        }
    }

    /**
     * 只对真实 token（attention_mask=1）求平均，再做 L2 归一化；这样余弦相似度 = 向量点积。
     */
    private float[] meanPoolAndNormalize(float[][] tokenVectors, long[] mask) {
        int seqLen = Math.min(tokenVectors.length, mask.length);
        int dim = tokenVectors[0].length;
        float[] pooled = new float[dim];
        long valid = 0;
        for (int t = 0; t < seqLen; t++) {
            if (mask[t] == 0) {
                continue;
            }
            float[] vec = tokenVectors[t];
            for (int d = 0; d < dim; d++) {
                pooled[d] += vec[d];
            }
            valid++;
        }
        if (valid == 0) {
            return pooled;
        }
        double norm = 0;
        for (int d = 0; d < dim; d++) {
            pooled[d] /= valid;
            norm += pooled[d] * pooled[d];
        }
        norm = Math.sqrt(norm);
        if (norm > 1e-8) {
            for (int d = 0; d < dim; d++) {
                pooled[d] = (float) (pooled[d] / norm);
            }
        }
        return pooled;
    }

    /**
     * 用一句探针文本跑一遍，拿到真实输出维度，避免写死模型维度。
     */
    private int resolveDimensions() {
        return embedText("维度探测").length;
    }
}