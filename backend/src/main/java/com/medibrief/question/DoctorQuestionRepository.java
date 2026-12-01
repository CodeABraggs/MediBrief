package com.medibrief.question;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DoctorQuestionRepository extends JpaRepository<DoctorQuestion, Long> {

    List<DoctorQuestion> findByDoctorIdOrderByIdAsc(Long doctorId);

    List<DoctorQuestion> findByDoctorIdAndCategoryInOrderByIdAsc(Long doctorId, Collection<String> categories);
}
