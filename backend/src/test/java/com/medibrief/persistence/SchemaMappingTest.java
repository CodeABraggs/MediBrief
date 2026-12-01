package com.medibrief.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import com.medibrief.agentlog.AgentLog;
import com.medibrief.agentlog.AgentLogRepository;
import com.medibrief.caselog.CaseEntry;
import com.medibrief.caselog.CaseEntryType;
import com.medibrief.caselog.CaseLogService;
import com.medibrief.report.Confidence;
import com.medibrief.report.Report;
import com.medibrief.report.ReportRepository;
import com.medibrief.report.ReportType;
import com.medibrief.user.Role;
import com.medibrief.user.User;
import com.medibrief.user.UserRepository;
import com.medibrief.visit.Visit;
import com.medibrief.visit.VisitRepository;

/** Checks that every entity saves and loads against the Flyway schema. */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class SchemaMappingTest {

    @Autowired UserRepository userRepository;
    @Autowired ReportRepository reportRepository;
    @Autowired VisitRepository visitRepository;
    @Autowired CaseLogService caseLogService;
    @Autowired AgentLogRepository agentLogRepository;

    @Test
    void entitiesRoundTripAndCaseLogIsOrdered() {
        User patient = userRepository.save(new User(null, "9111111111", "hash", Role.PATIENT, "P"));
        User doctor = userRepository.save(new User("d@x.test", null, "hash", Role.DOCTOR, "D"));

        Report report = reportRepository.save(new Report(patient.getId(), "cbc.png", "image/png", "1/cbc.png"));
        report.completeExtraction(ReportType.LAB_REPORT, LocalDate.of(2026, 10, 28),
                "Hb: 10.2 g/dL (LOW)", "{}", Confidence.HIGH);
        reportRepository.flush();

        Visit visit = visitRepository.save(new Visit(patient.getId(), doctor.getId(), 6, List.of(report.getId())));
        visitRepository.flush();

        caseLogService.append(visit.getId(), CaseEntryType.TRANSCRIPT, "I have fever for 3 days");
        caseLogService.append(visit.getId(), CaseEntryType.INITIAL_SUMMARY, "Fever x3 days [Patient]");
        caseLogService.append(visit.getId(), CaseEntryType.QUESTION, "Do you have chills?");

        List<CaseEntry> entries = caseLogService.getEntries(visit.getId());
        assertThat(entries).extracting(CaseEntry::getSequenceNo).containsExactly(1, 2, 3);
        assertThat(entries).extracting(CaseEntry::getType).containsExactly(
                CaseEntryType.TRANSCRIPT, CaseEntryType.INITIAL_SUMMARY, CaseEntryType.QUESTION);

        agentLogRepository.save(new AgentLog(visit.getId(), null, "SummaryAgent", "in", "out",
                "because", "groq", "test-model", 120, 80, 200, 42L, true));
        assertThat(agentLogRepository.findByVisitIdOrderByCreatedAtAsc(visit.getId())).singleElement()
                .satisfies(log -> {
                    assertThat(log.getProvider()).isEqualTo("groq");
                    assertThat(log.getTotalTokens()).isEqualTo(200);
                });

        Visit loaded = visitRepository.findById(visit.getId()).orElseThrow();
        assertThat(loaded.getReportIds()).containsExactly(report.getId());
    }

    @Test
    void extractedTextCannotBeOverwritten() {
        Report report = new Report(1L, "rx.jpg", "image/jpeg", "1/rx.jpg");
        report.completeExtraction(ReportType.PRESCRIPTION, null, "Metformin 500 mg", "{}", Confidence.LOW);
        assertThatThrownBy(() -> report.completeExtraction(ReportType.OTHER, null, "x", "{}", Confidence.HIGH))
                .isInstanceOf(IllegalStateException.class);
    }
}
