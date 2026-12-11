package com.medibrief.doctor;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ConsultationNoteRepository extends JpaRepository<ConsultationNote, Long> {
    Optional<ConsultationNote> findFirstByVisitIdOrderByIdDesc(Long visitId);
}
