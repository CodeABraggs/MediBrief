package com.medibrief.agentlog;

import java.util.List;

import org.springframework.data.repository.Repository;

/** Insert-and-read-only, like the case log. */
public interface AgentLogRepository extends Repository<AgentLog, Long> {

    AgentLog save(AgentLog log);

    List<AgentLog> findByVisitIdOrderByCreatedAtAsc(Long visitId);

    List<AgentLog> findByReportIdOrderByCreatedAtAsc(Long reportId);
}
