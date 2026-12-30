package com.apesource.ai.pojo;

/** 智能助手响应：chatId 用于多轮会话记忆，answer 为模型最终回复 */
public class ChatResponse {

    private String chatId;
    private String answer;

    public ChatResponse() {
    }

    public ChatResponse(String chatId, String answer) {
        this.chatId = chatId;
        this.answer = answer;
    }

    public String getChatId() {
        return chatId;
    }

    public void setChatId(String chatId) {
        this.chatId = chatId;
    }

    public String getAnswer() {
        return answer;
    }

    public void setAnswer(String answer) {
        this.answer = answer;
    }
}