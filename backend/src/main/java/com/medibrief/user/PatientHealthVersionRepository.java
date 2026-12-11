package com.medibrief.user;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

interface PatientHealthVersionRepository extends JpaRepository<PatientHealthVersion, Long> {
    List<PatientHealthVersion> findByPatientIdOrderByIdDesc(Long patientId);

    List<PatientHealthVersion> findByPatientIdAndIdIn(Long patientId, List<Long> ids);
}
