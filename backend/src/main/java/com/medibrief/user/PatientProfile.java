package com.medibrief.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Extra details for a PATIENT user. Shares its primary key with the user. */
@Entity
@Table(name = "patient_profiles")
public class PatientProfile {

    @Id
    @Column(name = "user_id")
    private Long userId;

    private Integer age;

    private String gender;

    @Column(name = "known_conditions")
    private String knownConditions;

    @Column(length = 160)
    private String place;
    @Column(name = "medical_history")
    private String medicalHistory;
    @Column(name = "family_history")
    private String familyHistory;
    @Column(name = "other_health_info")
    private String otherHealthInfo;

    public void updateHealthProfile(String place, String conditions, String medicalHistory,
                                    String familyHistory, String otherHealthInfo) {
        this.place = place;
        this.knownConditions = conditions;
        this.medicalHistory = medicalHistory;
        this.familyHistory = familyHistory;
        this.otherHealthInfo = otherHealthInfo;
    }

    public String getPlace() { return place; }
    public String getMedicalHistory() { return medicalHistory; }
    public String getFamilyHistory() { return familyHistory; }
    public String getOtherHealthInfo() { return otherHealthInfo; }

    protected PatientProfile() {
    }

    public PatientProfile(Long userId, Integer age, String gender, String knownConditions) {
        this.userId = userId;
        this.age = age;
        this.gender = gender;
        this.knownConditions = knownConditions;
    }

    public Long getUserId() {
        return userId;
    }

    public Integer getAge() {
        return age;
    }

    public String getGender() {
        return gender;
    }

    public String getKnownConditions() {
        return knownConditions;
    }
}
