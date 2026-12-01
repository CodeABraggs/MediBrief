package com.medibrief.agents;

/** The patient facts every agent may use. */
public record PatientContext(String fullName, Integer age, String gender, String knownConditions,
                             String place, String medicalHistory, String familyHistory, String otherHealthInfo) {

    public PatientContext(String fullName, Integer age, String gender, String knownConditions) {
        this(fullName, age, gender, knownConditions, null, null, null, null);
    }

    public String toPromptText() {
        return "Age: " + (age == null ? "unknown" : age)
                + "\nGender: " + (gender == null ? "unknown" : gender)
                + "\nPlace: " + reported(place)
                + "\nKnown conditions: " + reported(knownConditions)
                + "\nMedical history: " + reported(medicalHistory)
                + "\nFamily history: " + reported(familyHistory)
                + "\nOther health information: " + reported(otherHealthInfo);
    }

    private static String reported(String value) {
        return value == null || value.isBlank() ? "not reported" : value;
    }
}
