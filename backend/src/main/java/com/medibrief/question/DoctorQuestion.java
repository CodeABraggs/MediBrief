package com.medibrief.question;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A question a doctor wants asked before they see a patient, in one category.
 * The Follow-up Agent asks it (in its own words, and only if it is not answered
 * already) in visits of that category; "general" questions apply to every visit.
 */
@Entity
@Table(name = "doctor_questions")
public class DoctorQuestion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "doctor_id", nullable = false, updatable = false)
    private Long doctorId;

    @Column(nullable = false, length = 50)
    private String category;

    @Column(name = "question_text", nullable = false, length = 500)
    private String text;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected DoctorQuestion() {
    }

    public DoctorQuestion(Long doctorId, String category, String text) {
        this.doctorId = doctorId;
        this.category = category;
        this.text = text;
        this.createdAt = Instant.now();
    }

    public void change(String category, String text) {
        this.category = category;
        this.text = text;
    }

    public Long getId() {
        return id;
    }

    public Long getDoctorId() {
        return doctorId;
    }

    public String getCategory() {
        return category;
    }

    public String getText() {
        return text;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
