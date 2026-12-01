package com.medibrief.agentlog;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records every LLM call (one row per call). This is what makes the AI's
 * decisions visible: the doctor's "AI trace" tab and the evaluation read it.
 */
@Service
public class AgentLogService {

    private final AgentLogRepository repository;

    public AgentLogService(AgentLogRepository repository) {
        this.repository = repository;
    }

    /** Everything known about one AI call. Tokens are null when the API does not report them. */
    public record Entry(Long visitId, Long reportId, String agentName, String provider, String model,
                        String inputText, String outputText, String reasoning,
                        Integer promptTokens, Integer completionTokens, Integer totalTokens,
                        long latencyMs, boolean success) {
    }

    @Transactional
    public AgentLog record(Entry e) {
        return repository.save(new AgentLog(e.visitId(), e.reportId(), e.agentName(), e.inputText(),
                e.outputText(), e.reasoning(), e.provider(), e.model(), e.promptTokens(),
                e.completionTokens(), e.totalTokens(), e.latencyMs(), e.success()));
    }

    @Transactional(readOnly = true)
    public List<AgentLog> forVisit(Long visitId) {
        return repository.findByVisitIdOrderByCreatedAtAsc(visitId);
    }

    @Transactional(readOnly = true)
    public List<AgentLog> forReport(Long reportId) {
        return repository.findByReportIdOrderByCreatedAtAsc(reportId);
    }
}
