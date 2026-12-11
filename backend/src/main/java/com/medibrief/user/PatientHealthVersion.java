package com.medibrief.user;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "patient_health_versions")
class PatientHealthVersion {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @Column(name = "patient_id", nullable = false, updatable = false)
    Long patientId;

    @Column(nullable = false, length = 100, updatable = false)
    String label;

    @Column(name = "profile_json", nullable = false, updatable = false)
    String profileJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    Instant createdAt;

    protected PatientHealthVersion() {
    }

    PatientHealthVersion(Long patientId, String label, String profileJson) {
        this.patientId = patientId;
        this.label = label;
        this.profileJson = profileJson;
        this.createdAt = Instant.now();
    }
}
