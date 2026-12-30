package com.apesource.ai.knowledge;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 训练与营养科普知识库（RAG 的检索端）。
 *
 * 流程：启动时读取 resources/knowledge/*.md -> 按二级标题切分成片段 -> 本地 BGE 中文模型向量化
 * -> 存进 Spring AI SimpleVectorStore（内存）-> 用户提问时按余弦相似度召回 TopK 片段。
 *
 * 说明：只放相对稳定的训练/营养科普资料，和 Function Calling 查询的实时业务数据严格分开。
 */
@Service
public class KnowledgeBaseService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeBaseService.class);

    /** 科普知识最低相似度：低于这个分数认为是无关内容，不注入 Prompt，避免干扰工具调用 */
    public static final double DEFAULT_THRESHOLD = 0.52;

    /**
     * 多轮追问识别：省略主语的短问句，或带有指代/承接词的问句。
     * 命中这些情况时，RAG 检索会把上一轮用户问题拼进来，避免“那一周练几次”脱离上下文检索跑偏。
     */
    private static final Pattern FOLLOW_UP_PATTERN = Pattern.compile(
            "^(那|那么|这|这个|那个|这些|那些|它|它们|上面|前面|刚才|还有|如果|所以|然后|接着|具体|为什么|怎么|咋|多久|几次|多少|能不能|可以|要不要|哪种|哪个)"
                    + "|(呢|吗)[？?]?$");
    private static final int FOLLOW_UP_MAX_LEN = 12;

    /**
     * 业务查询意图守卫：余额、订单、商城价格、排课名额等明确业务查询交给 Function Calling，
     * 不进入 RAG，避免“商城里乳清蛋白粉多少钱”被高相似度注入科普资料造成干扰。
     */
    private static final Pattern BUSINESS_QUERY_PATTERN = Pattern.compile(
            "余额|钱包|会员卡|订单|商城|商品|多少钱|价格|库存|名额|预约|约课|排课|课程表|有什么课|哪几节课|"
                    + "退卡|转让|退款|充值|支付|帮我查|查一下|最近练了|训练记录|我的预约|健身餐有哪些|哪些健身餐|有什么健身餐");

    private final EmbeddingModel embeddingModel;
    private final PathMatchingResourcePatternResolver resourceResolver = new PathMatchingResourcePatternResolver();

    private VectorStore vectorStore;
    private int documentCount;
    private int chunkCount;

    public KnowledgeBaseService(EmbeddingModel embeddingModel) {
        this.embeddingModel = embeddingModel;
    }

    @PostConstruct
    public void init() {
        long start = System.currentTimeMillis();
        try {
            List<Document> chunks = loadChunks();
            if (chunks.isEmpty()) {
                log.warn("知识库为空：resources/knowledge 下没有找到 .md 文档");
                return;
            }
            this.vectorStore = SimpleVectorStore.builder(embeddingModel).build();
            this.vectorStore.add(chunks);
            this.chunkCount = chunks.size();
            this.documentCount = (int) chunks.stream()
                    .map(d -> d.getMetadata().get("source"))
                    .distinct()
                    .count();
            log.info("知识库初始化完成：{} 篇文档，切分为 {} 个片段，向量化耗时 {} ms",
                    documentCount, chunkCount, System.currentTimeMillis() - start);
        } catch (Exception e) {
            // 知识库失败不能影响业务工具查询，降级为不使用 RAG
            log.error("知识库初始化失败，RAG 将降级关闭", e);
            this.vectorStore = null;
            this.chunkCount = 0;
            this.documentCount = 0;
        }
    }

    public boolean isReady() {
        return vectorStore != null && chunkCount > 0;
    }

    public int getDocumentCount() {
        return documentCount;
    }

    public int getChunkCount() {
        return chunkCount;
    }

    /**
     * 按问题检索最相关的科普片段。
     *
     * @param query     用户当前提问
     * @param topK      最多返回几条
     * @param threshold 最低相似度（0~1）
     */
    public List<KnowledgeHit> search(String query, int topK, double threshold) {
        if (!isReady() || !StringUtils.hasText(query)) {
            return List.of();
        }
        if (isBusinessLookup(query)) {
            return List.of();
        }
        int k = Math.max(1, Math.min(topK, 10));
        try {
            List<Document> docs = vectorStore.similaritySearch(SearchRequest.builder()
                    .query(query.trim())
                    .topK(k)
                    .similarityThreshold(threshold)
                    .build());
            List<KnowledgeHit> hits = new ArrayList<>();
            if (docs != null) {
                for (Document d : docs) {
                    Map<String, Object> m = d.getMetadata();
                    double score = d.getScore() == null ? 0.0 : d.getScore();
                    hits.add(new KnowledgeHit(
                            str(m.get("source")),
                            str(m.get("title")),
                            str(m.get("section")),
                            Math.round(score * 1000.0) / 1000.0,
                            d.getText()
                    ));
                }
            }
            return hits;
        } catch (Exception e) {
            log.error("知识库检索失败，query={}", query, e);
            return List.of();
        }
    }

    public List<KnowledgeHit> search(String query, int topK) {
        return search(query, topK, DEFAULT_THRESHOLD);
    }

    /**
     * 多轮对话上下文检索：
     * 1. 普通独立问题：直接按当前句检索；
     * 2. 省略主语的追问（如上一轮问“新手怎么开始练”，当前问“那一周练几次？”）：
     *    同时用“上一轮问题 + 当前问题”做一次上下文检索，并与当前句检索结果合并去重、按相似度取 TopK。
     *    这样既不会丢掉当前句本身明确的主题，也能补回被省略的主语。
     */
    public List<KnowledgeHit> searchWithContext(String query, String previousUserQuestion, int topK, double threshold) {
        if (!isReady() || !StringUtils.hasText(query)) {
            return List.of();
        }
        String current = query.trim();
        String previous = previousUserQuestion == null ? "" : previousUserQuestion.trim();
        if (!StringUtils.hasText(previous) || !isFollowUpQuestion(current)) {
            return search(current, topK, threshold);
        }
        List<KnowledgeHit> direct = search(current, topK, threshold);
        List<KnowledgeHit> contextual = search(previous + "\n" + current, topK, threshold);
        if (contextual.isEmpty()) {
            return direct;
        }
        if (direct.isEmpty()) {
            return contextual;
        }
        Map<String, KnowledgeHit> merged = new LinkedHashMap<>();
        for (KnowledgeHit h : contextual) {
            merged.put(hitKey(h), h);
        }
        for (KnowledgeHit h : direct) {
            merged.merge(hitKey(h), h, (a, b) -> b.score() >= a.score() ? b : a);
        }
        int k = Math.max(1, Math.min(topK, 10));
        return merged.values().stream()
                .sorted(Comparator.comparingDouble(KnowledgeHit::score).reversed())
                .limit(k)
                .toList();
    }

    public List<KnowledgeHit> searchWithContext(String query, String previousUserQuestion, int topK) {
        return searchWithContext(query, previousUserQuestion, topK, DEFAULT_THRESHOLD);
    }

    public boolean isFollowUpQuestion(String query) {
        if (!StringUtils.hasText(query)) {
            return false;
        }
        String q = query.trim();
        return q.length() <= FOLLOW_UP_MAX_LEN || FOLLOW_UP_PATTERN.matcher(q).find();
    }

    public boolean isBusinessLookup(String query) {
        return StringUtils.hasText(query) && BUSINESS_QUERY_PATTERN.matcher(query).find();
    }

    private String hitKey(KnowledgeHit h) {
        return h.source() + "#" + h.section();
    }

    /**
     * 拼装给大模型的知识库参考资料；没有命中时返回空字符串。
     */
    public String buildContext(String query) {
        return buildContext(search(query, 4));
    }

    public String buildContext(List<KnowledgeHit> hits) {
        if (hits == null || hits.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("【知识库参考资料（训练与营养科普）】\n");
        for (int i = 0; i < hits.size(); i++) {
            KnowledgeHit h = hits.get(i);
            sb.append("资料").append(i + 1).append("：")
                    .append(h.title()).append(" · ").append(h.section())
                    .append("（相似度 ").append(h.score()).append("）\n")
                    .append(h.content().trim()).append("\n\n");
        }
        return sb.toString().trim();
    }

    // ==================== 文档读取与切分 ====================

    private List<Document> loadChunks() throws IOException {
        Resource[] resources = resourceResolver.getResources("classpath*:knowledge/*.md");
        Arrays.sort(resources, Comparator.comparing(r -> String.valueOf(r.getFilename())));
        List<Document> all = new ArrayList<>();
        for (Resource resource : resources) {
            String filename = resource.getFilename() == null ? "unknown.md" : resource.getFilename();
            String markdown = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            all.addAll(splitMarkdown(filename, markdown));
        }
        return all;
    }

    /**
     * 按 Markdown 二级标题切分：每段都把“文章标题 + 小节标题”拼到正文前面，
     * 这样短片段也有完整语义，检索“肩颈怎么练”不会只命中一个孤立的动作名。
     */
    private List<Document> splitMarkdown(String filename, String markdown) {
        List<Document> chunks = new ArrayList<>();
        String title = filename;
        String section = "";
        StringBuilder body = new StringBuilder();

        String[] lines = markdown.replace("\r\n", "\n").split("\n");
        for (String raw : lines) {
            String line = raw.trim();
            if (line.startsWith("# ")) {
                title = line.substring(2).trim();
            } else if (line.startsWith("## ")) {
                flushChunk(chunks, filename, title, section, body);
                section = line.substring(3).trim();
                body.setLength(0);
            } else if (!line.isEmpty()) {
                if (body.length() > 0) {
                    body.append("\n");
                }
                body.append(line);
            }
        }
        flushChunk(chunks, filename, title, section, body);
        return chunks;
    }

    private void flushChunk(List<Document> chunks, String filename, String title, String section, StringBuilder body) {
        String text = body.toString().trim();
        if (text.isEmpty()) {
            return;
        }
        String heading = StringUtils.hasText(section) ? title + " · " + section : title;
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("source", filename);
        metadata.put("title", title);
        metadata.put("section", section);
        chunks.add(new Document("【" + heading + "】\n" + text, metadata));
    }

    private String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}