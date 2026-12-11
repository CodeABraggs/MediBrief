package com.medibrief.agents;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.medibrief.user.PatientHealthHistory.Version;

/** The patient facts every agent may use. */
public record PatientContext(String fullName, Integer age, String gender, String knownConditions,
                             String place, String medicalHistory, String familyHistory, String otherHealthInfo,
                             List<Version> healthHistoryVersions) {

    public PatientContext {
        healthHistoryVersions = healthHistoryVersions == null ? List.of() : List.copyOf(healthHistoryVersions);
    }

    public PatientContext(String fullName, Integer age, String gender, String knownConditions) {
        this(fullName, age, gender, knownConditions, null, null, null, null);
    }

    public PatientContext(String fullName, Integer age, String gender, String knownConditions, String place,
                          String medicalHistory, String familyHistory, String otherHealthInfo) {
        this(fullName, age, gender, knownConditions, place, medicalHistory, familyHistory, otherHealthInfo, List.of());
    }

    public boolean hasCurrentHistory() {
        return Stream.of(place, knownConditions, medicalHistory, familyHistory, otherHealthInfo)
                .anyMatch(value -> value != null && !value.isBlank());
    }

    public String toPromptText() {
        String current = "Age: " + (age == null ? "unknown" : age)
                + "\nGender: " + (gender == null ? "unknown" : gender)
                + healthDetails(place, knownConditions, medicalHistory, familyHistory, otherHealthInfo);
        if (healthHistoryVersions.isEmpty()) return current;
        return current + "\n\nSelected patient-reported health history versions. The saved dates are not clinical event dates. Preserve conflicts between accounts.\n"
                + healthHistoryVersions.stream().map(version -> {
                    var profile = version.profile();
                    return "Version: " + version.label() + " (saved " + version.createdAt() + ")"
                            + healthDetails(profile.place(), profile.knownConditions(), profile.medicalHistory(),
                                    profile.familyHistory(), profile.otherHealthInfo());
                }).collect(Collectors.joining("\n\n"));
    }

    private static String healthDetails(String place, String conditions, String history, String family, String other) {
        return "\nPlace: " + reported(place) + "\nKnown conditions: " + reported(conditions)
                + "\nMedical history: " + reported(history) + "\nFamily history: " + reported(family)
                + "\nOther health information: " + reported(other);
    }

    private static String reported(String value) {
        return value == null || value.isBlank() ? "not reported" : value;
    }
}
