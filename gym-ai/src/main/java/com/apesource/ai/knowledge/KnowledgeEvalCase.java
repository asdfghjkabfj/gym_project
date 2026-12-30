package com.apesource.ai.knowledge;

/**
 * RAG 评测样例：一条问题对应预期命中的知识库文章/小节，或一个不应命中知识库的业务问题。
 */
public class KnowledgeEvalCase {

    private String id;
    private String question;
    private String expectedTitle;
    private String expectedSection;
    private boolean expectHit;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getQuestion() {
        return question;
    }

    public void setQuestion(String question) {
        this.question = question;
    }

    public String getExpectedTitle() {
        return expectedTitle;
    }

    public void setExpectedTitle(String expectedTitle) {
        this.expectedTitle = expectedTitle;
    }

    public String getExpectedSection() {
        return expectedSection;
    }

    public void setExpectedSection(String expectedSection) {
        this.expectedSection = expectedSection;
    }

    public boolean isExpectHit() {
        return expectHit;
    }

    public void setExpectHit(boolean expectHit) {
        this.expectHit = expectHit;
    }
}