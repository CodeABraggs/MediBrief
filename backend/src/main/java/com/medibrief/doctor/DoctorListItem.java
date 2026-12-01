package com.medibrief.doctor;

/** What a patient sees when choosing a doctor. */
public record DoctorListItem(Long id, String fullName, String specialization, String hospitalName) {
}
