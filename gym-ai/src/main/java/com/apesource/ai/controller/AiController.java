package com.apesource.ai.controller;

import com.apesource.ai.common.Result;
import com.apesource.ai.constants.AiPrompts;
import com.apesource.ai.knowledge.KnowledgeBaseService;
import com.apesource.ai.knowledge.KnowledgeHit;
import com.apesource.ai.pojo.ChatRequest;
import com.apesource.ai.pojo.ChatResponse;
import com.apesource.ai.tools.ToolContextHolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.springframework.ai.chat.client.advisor.AbstractChatMemoryAdvisor.CHAT_MEMORY_CONVERSATION_ID_KEY;

/**
 * 炼域智能助手接口（Function Calling）。
 * 外部统一走网关：POST /api/ai/chat（网关 StripPrefix=1 后到这里是 /ai/chat）。
 * 网关已验签并注入 X-User-Id / X-User-Role，同时把 Authorization 透传过来，
 * 工具再带着这份 token 调网关，复用现有鉴权和权限规则。
 */
@RestController
@RequestMapping("/ai")
public class AiController {

    private static final Logger log = LoggerFactory.getLogger(AiController.class);

    private final ChatClient gymChatClient;
    private final KnowledgeBaseService knowledgeBaseService;
    private final ChatMemory chatMemory;

    public AiController(ChatClient gymChatClient, KnowledgeBaseService knowledgeBaseService, ChatMemory chatMemory) {
        this.gymChatClient = gymChatClient;
        this.knowledgeBaseService = knowledgeBaseService;
        this.chatMemory = chatMemory;
    }

    @PostMapping("/chat")
    public Result<ChatResponse> chat(@RequestBody(required = false) ChatRequest request,
                                     @RequestHeader(value = "Authorization", required = false) String authorization,
                                     @RequestHeader(value = "X-User-Id", required = false) Long userId,
                                     @RequestHeader(value = "X-User-Role", required = false) String role) {
        String prompt = request == null ? null : request.getPrompt();
        if (!StringUtils.hasText(prompt)) {
            return Result.fail("请输入你想咨询的问题");
        }
        if (!StringUtils.hasText(authorization)) {
            return Result.fail("请先登录");
        }
        String chatId = StringUtils.hasText(request.getChatId())
                ? request.getChatId()
                : UUID.randomUUID().toString();

        // RAG：只在训练/营养科普问题命中知识库（相似度过阈值）时注入参考资料；
        // 查余额、课程、订单这类业务问题通常不过阈值，不会干扰 Function Calling。
        // 多轮追问时把上一轮用户问题一并用于检索，修补“省略主语”导致的检索跑偏。
        String query = prompt.trim();
        String previousUserQuestion = lastUserQuestion(chatId);
        boolean contextualized = StringUtils.hasText(previousUserQuestion)
                && knowledgeBaseService.isFollowUpQuestion(query);
        List<KnowledgeHit> knowledgeHits = knowledgeBaseService.searchWithContext(query, previousUserQuestion, 4);
        String knowledgeContext = knowledgeBaseService.buildContext(knowledgeHits);
        String systemPrompt = AiPrompts.buildSystemPrompt(LocalDate.now(), knowledgeContext);
        if (!knowledgeHits.isEmpty()) {
            log.info("RAG context injected, chatId={}, contextualized={}, previous=\"{}\", query=\"{}\", hits={}",
                    chatId, contextualized, previousUserQuestion, query,
                    knowledgeHits.stream().map(h -> h.title() + "/" + h.section() + ":" + h.score()).toList());
        } else {
            log.info("RAG no hit, chatId={}, contextualized={}, query=\"{}\"", chatId, contextualized, query);
        }

        ToolContextHolder.set(authorization, userId, role);
        try {
            String answer = gymChatClient.prompt()
                    .system(systemPrompt)
                    .user(prompt.trim())
                    .advisors(a -> a.param(CHAT_MEMORY_CONVERSATION_ID_KEY, chatId))
                    .call()
                    .content();
            if (!StringUtils.hasText(answer)) {
                answer = "小炼暂时没想到答案，换个说法再试试～";
            }
            return Result.ok(new ChatResponse(chatId, answer));
        } catch (Exception e) {
            log.error("AI assistant call failed, chatId={}", chatId, e);
            return Result.fail("小炼助手暂时开小差了，请稍后再试");
        } finally {
            ToolContextHolder.clear();
        }
    }

    /**
     * 从会话记忆里取最近一条用户提问（不包含当前这句，因为当前句是在 ChatClient 调用时才写入记忆）。
     */
    private String lastUserQuestion(String chatId) {
        try {
            List<Message> history = chatMemory.get(chatId, 8);
            if (history == null || history.isEmpty()) {
                return "";
            }
            for (int i = history.size() - 1; i >= 0; i--) {
                Message m = history.get(i);
                if (m instanceof UserMessage && StringUtils.hasText(m.getText())) {
                    return m.getText().trim();
                }
            }
        } catch (Exception e) {
            log.warn("读取会话历史失败，chatId={}", chatId, e);
        }
        return "";
    }

    @GetMapping("/health")
    public Result<String> health() {
        return Result.ok("ok");
    }
}