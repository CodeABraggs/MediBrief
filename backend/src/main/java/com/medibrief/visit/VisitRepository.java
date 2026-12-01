package com.medibrief.visit;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface VisitRepository extends JpaRepository<Visit, Long> {

    List<Visit> findByPatientIdOrderByCreatedAtDesc(Long patientId);

    List<Visit> findByDoctorIdOrderByCreatedAtDesc(Long doctorId);

    List<Visit> findByDoctorIdAndStatusOrderByCreatedAtDesc(Long doctorId, VisitStatus status);

    /** True if this report is attached to any visit assigned to this doctor. */
    @Query("select count(v) > 0 from Visit v join v.reportIds r where v.doctorId = :doctorId and r = :reportId")
    boolean isReportVisibleToDoctor(@Param("doctorId") Long doctorId, @Param("reportId") Long reportId);
}
