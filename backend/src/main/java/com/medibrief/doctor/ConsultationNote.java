package com.medibrief.doctor;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "consultation_notes")
public class ConsultationNote {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "visit_id", nullable = false)
    private Long visitId;

    private String insights;
    private String medicines;

    @Column(name = "medication_entries")
    private String medicationEntries;

    @Column(name = "saved_at", nullable = false)
    private Instant savedAt;

    protected ConsultationNote() {
    }

    ConsultationNote(Long visitId, String insights, String medicines, String medicationEntries) {
        this.visitId = visitId;
        this.insights = insights;
        this.medicines = medicines;
        this.medicationEntries = medicationEntries;
        this.savedAt = Instant.now();
    }

    public String getInsights() {
        return insights;
    }

    public Long getId() {
        return id;
    }

    public String getMedicationEntries() {
        return medicationEntries;
    }

    public String getMedicines() {
        return medicines;
    }

    public Instant getSavedAt() {
        return savedAt;
    }
}
