package com.medibrief.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Extra details for a DOCTOR user. summaryTemplate is the doctor's preferred
 * summary format; the Formatter Agent follows it exactly.
 */
@Entity
@Table(name = "doctor_profiles")
public class DoctorProfile {

    @Id
    @Column(name = "user_id")
    private Long userId;

    private String specialization;

    @Column(name = "hospital_name")
    private String hospitalName;

    @Column(name = "summary_template", nullable = false)
    private String summaryTemplate;

    /** Which predefined template (resources/templates/catalog) the summary template came from. */
    @Column(name = "template_id", nullable = false)
    private String templateId;

    protected DoctorProfile() {
    }

    public DoctorProfile(Long userId, String specialization, String hospitalName, String templateId,
                         String summaryTemplate) {
        this.userId = userId;
        this.specialization = specialization;
        this.hospitalName = hospitalName;
        this.templateId = templateId;
        this.summaryTemplate = summaryTemplate;
    }

    public Long getUserId() {
        return userId;
    }

    public String getSpecialization() {
        return specialization;
    }

    public String getHospitalName() {
        return hospitalName;
    }

    public String getSummaryTemplate() {
        return summaryTemplate;
    }

    public String getTemplateId() {
        return templateId;
    }

    /** Doctors choose one of the predefined templates; both the id and its text are stored. */
    public void useTemplate(String templateId, String summaryTemplate) {
        this.templateId = templateId;
        this.summaryTemplate = summaryTemplate;
    }
}
