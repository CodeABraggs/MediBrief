package com.medibrief.visit;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface VisitRepository extends JpaRepository<Visit, Long> {

    List<Visit> findByPatientIdAndDiscardedAtIsNullOrderByCreatedAtDesc(Long patientId);

    Optional<Visit> findByPatientIdAndClientDraftId(Long patientId, String clientDraftId);

    @Query("""
            select v from Visit v where v.doctorId = :doctorId and v.submittedAt is not null
            and (:status is null or v.status = :status) order by v.submittedAt desc, v.id desc
            """)
    List<Visit> findSubmittedForDoctor(Long doctorId, VisitStatus status);

    @Modifying(clearAutomatically = true)
    @Query("""
            update Visit v set v.seenAt = case when :seen = true then coalesce(v.seenAt, :now) else null end
            where v.id = :id and v.doctorId = :doctorId and v.submittedAt is not null and v.discardedAt is null
            """)
    int setConsultationSeen(Long id, Long doctorId, boolean seen, Instant now);

    @Transactional
    @Modifying
    @Query("""
            update Visit v set v.submittedAt = :now, v.updatedAt = :now,
                v.status = com.medibrief.visit.VisitStatus.FORMATTING
            where v.id = :id and v.discardedAt is null and v.submittedAt is null
                and v.status = com.medibrief.visit.VisitStatus.REVIEW
            """)
    int claimSubmission(Long id, Instant now);

    @Transactional
    @Modifying
    @Query("""
            update Visit v set v.discardedAt = :now, v.updatedAt = :now
            where v.id = :id and v.patientId = :patientId and v.discardedAt is null and v.submittedAt is null
            """)
    int discardDraft(Long id, Long patientId, Instant now);

    /** Claim a failed visit before running AI outside the transaction. */
    @Transactional
    @Modifying
    @Query("""
            update Visit v set v.status = :next, v.failureReason = null, v.updatedAt = :now
            where v.id = :id and v.discardedAt is null and v.status = com.medibrief.visit.VisitStatus.FAILED
            """)
    int claimRetry(@Param("id") Long id, @Param("next") VisitStatus next, @Param("now") Instant now);

    /** A draft cannot grant access to its attached files. */
    @Query("select count(v) > 0 from Visit v join v.reportIds r where v.doctorId = :doctorId and v.submittedAt is not null and r = :reportId")
    boolean isReportVisibleToDoctor(@Param("doctorId") Long doctorId, @Param("reportId") Long reportId);
}
