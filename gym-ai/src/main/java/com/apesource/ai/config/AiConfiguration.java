package com.apesource.ai.config;

import com.apesource.ai.advisor.SystemFirstChatMemoryAdvisor;
import com.apesource.ai.constants.AiPrompts;
import com.apesource.ai.tools.GymTools;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.InMemoryChatMemory;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDate;

@Configuration
public class AiConfiguration {

    /** 工具调网关接口用；设置超时，避免某个业务服务没起来把 AI 请求一直挂住 */
    @Bean
    public RestTemplate restTemplate() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(15000);
        return new RestTemplate(factory);
    }

    /** 会话记忆：按 chatId 分别保存聊天记录，先用内存实现（重启后清空） */
    @Bean
    public ChatMemory chatMemory() {
        return new InMemoryChatMemory();
    }

    /**
     * 炼域智能助手 ChatClient（Function Calling）
     * 使用 DeepSeek（OpenAI 兼容协议），挂载 GymTools 里的 @Tool 方法。
     */
    @Bean
    public ChatClient gymChatClient(OpenAiChatModel model, ChatMemory chatMemory, GymTools gymTools) {
        String systemPrompt = AiPrompts.buildSystemPrompt(LocalDate.now(), "");

        return ChatClient
                .builder(model)
                .defaultSystem(systemPrompt)
                .defaultAdvisors(
                        new SimpleLoggerAdvisor(),
                        new SystemFirstChatMemoryAdvisor(chatMemory)
                )
                .defaultTools(gymTools)
                .build();
    }
}