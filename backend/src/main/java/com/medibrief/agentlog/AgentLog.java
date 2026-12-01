package com.medibrief.agentlog;

import java.time.Instant;

import org.hibernate.annotations.Immutable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A record of one LLM call: which agent, what went in, what came out, why it
 * decided that, which model, and how long it took. Shown on the doctor's
 * "AI trace" tab and used by the evaluation.
 */
@Entity
@Immutable
@Table(name = "agent_logs")
public class AgentLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "visit_id")
    private Long visitId;

    @Column(name = "report_id")
    private Long reportId;

    @Column(name = "agent_name", nullable = false)
    private String agentName;

    @Column(name = "input_text")
    private String inputText;

    @Column(name = "output_text")
    private String outputText;

    private String reasoning;

    private String provider;

    private String model;

    @Column(name = "prompt_tokens")
    private Integer promptTokens;

    @Column(name = "completion_tokens")
    private Integer completionTokens;

    @Column(name = "total_tokens")
    private Integer totalTokens;

    @Column(name = "latency_ms")
    private Long latencyMs;

    @Column(nullable = false)
    private boolean success;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected AgentLog() {
    }

    public AgentLog(Long visitId, Long reportId, String agentName, String inputText, String outputText,
                    String reasoning, String provider, String model, Integer promptTokens,
                    Integer completionTokens, Integer totalTokens, Long latencyMs, boolean success) {
        this.visitId = visitId;
        this.reportId = reportId;
        this.agentName = agentName;
        this.inputText = inputText;
        this.outputText = outputText;
        this.reasoning = reasoning;
        this.provider = provider;
        this.model = model;
        this.promptTokens = promptTokens;
        this.completionTokens = completionTokens;
        this.totalTokens = totalTokens;
        this.latencyMs = latencyMs;
        this.success = success;
        this.createdAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public Long getVisitId() {
        return visitId;
    }

    public Long getReportId() {
        return reportId;
    }

    public String getAgentName() {
        return agentName;
    }

    public String getInputText() {
        return inputText;
    }

    public String getOutputText() {
        return outputText;
    }

    public String getReasoning() {
        return reasoning;
    }

    public String getProvider() {
        return provider;
    }

    public Integer getPromptTokens() {
        return promptTokens;
    }

    public Integer getCompletionTokens() {
        return completionTokens;
    }

    public Integer getTotalTokens() {
        return totalTokens;
    }

    public String getModel() {
        return model;
    }

    public Long getLatencyMs() {
        return latencyMs;
    }

    public boolean isSuccess() {
        return success;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
