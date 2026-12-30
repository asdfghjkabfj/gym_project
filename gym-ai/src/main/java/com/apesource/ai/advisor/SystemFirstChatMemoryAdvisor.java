package com.apesource.ai.advisor;

import org.springframework.ai.chat.client.advisor.AbstractChatMemoryAdvisor;
import org.springframework.ai.chat.client.advisor.api.AdvisedRequest;
import org.springframework.ai.chat.client.advisor.api.AdvisedResponse;
import org.springframework.ai.chat.client.advisor.api.CallAroundAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAroundAdvisorChain;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.MessageAggregator;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 修复 Spring AI 1.0.0-M6 中 MessageChatMemoryAdvisor 与系统提示词配合时的消息顺序问题：
 * 让发给模型的顺序始终是 [系统提示词, 历史 user1, 历史 assistant1, ..., 当前 user]。
 */
public class SystemFirstChatMemoryAdvisor extends AbstractChatMemoryAdvisor<ChatMemory> {

    public SystemFirstChatMemoryAdvisor(ChatMemory chatMemory) {
        super(chatMemory);
    }

    @Override
    public AdvisedResponse aroundCall(AdvisedRequest advisedRequest, CallAroundAdvisorChain chain) {
        advisedRequest = this.before(advisedRequest);
        AdvisedResponse advisedResponse = chain.nextAroundCall(advisedRequest);
        this.observeAfter(advisedResponse);
        return advisedResponse;
    }

    @Override
    public Flux<AdvisedResponse> aroundStream(AdvisedRequest advisedRequest, StreamAroundAdvisorChain chain) {
        Flux<AdvisedResponse> advisedResponses = this.doNextWithProtectFromBlockingBefore(advisedRequest, chain,
                this::before);
        return new MessageAggregator().aggregateAdvisedResponse(advisedResponses, this::observeAfter);
    }

    private AdvisedRequest before(AdvisedRequest request) {
        String conversationId = this.doGetConversationId(request.adviseContext());
        int chatMemoryRetrieveSize = this.doGetChatMemoryRetrieveSize(request.adviseContext());

        List<Message> memoryMessages = this.getChatMemoryStore().get(conversationId, chatMemoryRetrieveSize);

        List<Message> advisedMessages = new ArrayList<>();
        String processedSystemText = request.systemText();
        if (StringUtils.hasText(processedSystemText)) {
            if (!CollectionUtils.isEmpty(request.systemParams())) {
                processedSystemText = new PromptTemplate(processedSystemText, request.systemParams()).render();
            }
            advisedMessages.add(new SystemMessage(processedSystemText));
        }
        advisedMessages.addAll(memoryMessages);
        if (!CollectionUtils.isEmpty(request.messages())) {
            advisedMessages.addAll(request.messages());
        }

        AdvisedRequest advisedRequest = AdvisedRequest.from(request)
                .messages(advisedMessages)
                .systemText("")
                .systemParams(Collections.emptyMap())
                .build();

        UserMessage userMessage = new UserMessage(request.userText(), request.media());
        this.getChatMemoryStore().add(conversationId, userMessage);
        return advisedRequest;
    }

    private void observeAfter(AdvisedResponse advisedResponse) {
        List<Message> assistantMessages = advisedResponse.response()
                .getResults()
                .stream()
                .map(g -> (Message) g.getOutput())
                .toList();
        this.getChatMemoryStore().add(this.doGetConversationId(advisedResponse.adviseContext()), assistantMessages);
    }
}