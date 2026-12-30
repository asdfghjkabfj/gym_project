package com.apesource.ai.pojo;

/** 智能助手请求体：{ "prompt": "明天有什么课？", "chatId": "可选，首次不传后端自动生成" } */
public class ChatRequest {

    private String prompt;
    private String chatId;

    public String getPrompt() {
        return prompt;
    }

    public void setPrompt(String prompt) {
        this.prompt = prompt;
    }

    public String getChatId() {
        return chatId;
    }

    public void setChatId(String chatId) {
        this.chatId = chatId;
    }
}