package com.medibrief.seed;

import java.time.LocalDate;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medibrief.auth.AuthService;
import com.medibrief.auth.dto.AuthResponse;
import com.medibrief.auth.dto.RegisterDoctorRequest;
import com.medibrief.auth.dto.RegisterPatientRequest;
import com.medibrief.report.Confidence;
import com.medibrief.report.Report;
import com.medibrief.report.ReportRepository;
import com.medibrief.report.ReportType;
import com.medibrief.report.extraction.ReportExtraction;
import com.medibrief.report.extraction.ReportExtraction.LabFinding;
import com.medibrief.report.extraction.ReportExtraction.Medication;
import com.medibrief.seed.SyntheticReportImages.LabRow;
import com.medibrief.storage.StorageService;
import com.medibrief.user.UserRepository;

/**
 * Creates demo accounts and synthetic reports on first start in the "dev"
 * profile, so the demo works immediately. Runs only when the users table is empty.
 *
 * The seeded reports come with their extraction already filled in (matching the
 * drawn image), so the demo works even before an OpenAI key is configured.
 * Reports uploaded through the app are always read by the real vision model.
 *
 * Logins (password for all: password123):
 *   Doctors:  dr.mehta@medibrief.test, dr.iyer@medibrief.test
 *   Patients: 9000000001, 9000000002
 */
@Component
@Profile("dev")
public class DevDataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DevDataSeeder.class);
    private static final String DEMO_PASSWORD = "password123";

    private final UserRepository userRepository;
    private final AuthService authService;
    private final ReportRepository reportRepository;
    private final StorageService storageService;
    private final ObjectMapper objectMapper;

    public DevDataSeeder(UserRepository userRepository, AuthService authService,
                         ReportRepository reportRepository, StorageService storageService,
                         ObjectMapper objectMapper) {
        this.userRepository = userRepository;
        this.authService = authService;
        this.reportRepository = reportRepository;
        this.storageService = storageService;
        this.objectMapper = objectMapper;
    }

    @Override
    public void run(String... args) throws Exception {
        if (userRepository.count() > 0) {
            return;
        }
        authService.registerDoctor(new RegisterDoctorRequest("dr.mehta@medibrief.test", DEMO_PASSWORD,
                "Dr. Anil Mehta", "General Medicine", "City General Hospital"));
        authService.registerDoctor(new RegisterDoctorRequest("dr.iyer@medibrief.test", DEMO_PASSWORD,
                "Dr. Kavya Iyer", "Internal Medicine", "City General Hospital"));

        AuthResponse ramesh = authService.registerPatient(new RegisterPatientRequest("9000000001", DEMO_PASSWORD,
                "Ramesh Kumar", 64, "Male", "Type 2 diabetes, high blood pressure"));
        AuthResponse sunita = authService.registerPatient(new RegisterPatientRequest("9000000002", DEMO_PASSWORD,
                "Sunita Rao", 29, "Female", null));

        seedRameshReports(ramesh.userId());
        seedSunitaReports(sunita.userId());

        log.info("Seeded demo data: 2 doctors, 2 patients, 3 synthetic reports (password: {})", DEMO_PASSWORD);
    }

    private void seedRameshReports(Long patientId) throws JsonProcessingException {
        List<LabRow> rows = List.of(
                new LabRow("HbA1c", "8.4", "%", "4.0 - 5.6", "H"),
                new LabRow("Fasting Blood Sugar", "162", "mg/dL", "70 - 100", "H"),
                new LabRow("Serum Creatinine", "1.1", "mg/dL", "0.7 - 1.3", ""),
                new LabRow("Total Cholesterol", "212", "mg/dL", "< 200", "H"));
        byte[] lab = SyntheticReportImages.labReport("Sunrise Diagnostics", "Ramesh Kumar", "28-10-2026",
                "Diabetes Panel", rows);
        saveSeededReport(patientId, "diabetes-panel.png", lab, new ReportExtraction(
                ReportType.LAB_REPORT, "2026-10-28", "Sunrise Diagnostics",
                rows.stream().map(DevDataSeeder::toFinding).toList(), List.of(), null, Confidence.HIGH));

        byte[] rx = SyntheticReportImages.prescription("Dr. P. Sen, MBBS", "Ramesh Kumar", "02-09-2026", List.of(
                "1. Tab. Metformin 500 mg - 1-0-1 after food",
                "2. Tab. Amlodipine 5 mg - 1-0-0",
                "3. Tab. Glimepiride 1 mg (?) - 1-0-0 before breakfast"));
        saveSeededReport(patientId, "prescription-sept.png", rx, new ReportExtraction(
                ReportType.PRESCRIPTION, "2026-09-02", "Dr. P. Sen", List.of(), List.of(
                        new Medication("Metformin", "500 mg", "twice a day after food", Confidence.HIGH),
                        new Medication("Amlodipine", "5 mg", "once a day in the morning", Confidence.HIGH),
                        new Medication("Glimepiride", "1 mg", "once a day before breakfast", Confidence.LOW)),
                null, Confidence.MEDIUM));
    }

    private void seedSunitaReports(Long patientId) throws JsonProcessingException {
        List<LabRow> rows = List.of(
                new LabRow("Haemoglobin", "10.2", "g/dL", "12.0 - 15.0", "L"),
                new LabRow("Total WBC Count", "11800", "cells/cu mm", "4000 - 11000", "H"),
                new LabRow("Platelet Count", "2.4", "lakh/cu mm", "1.5 - 4.5", ""),
                new LabRow("Neutrophils", "78", "%", "40 - 75", "H"));
        byte[] lab = SyntheticReportImages.labReport("CarePlus Labs", "Sunita Rao", "05-11-2026",
                "Complete Blood Count (CBC)", rows);
        saveSeededReport(patientId, "cbc-nov.png", lab, new ReportExtraction(
                ReportType.LAB_REPORT, "2026-11-05", "CarePlus Labs",
                rows.stream().map(DevDataSeeder::toFinding).toList(), List.of(), null, Confidence.HIGH));
    }

    private void saveSeededReport(Long patientId, String filename, byte[] png, ReportExtraction extraction)
            throws JsonProcessingException {
        String path = storageService.store("reports", patientId, png, "png");
        Report report = new Report(patientId, filename, "image/png", path);
        report.completeExtraction(extraction.reportType(), LocalDate.parse(extraction.reportDate()),
                extraction.toReadableText(), objectMapper.writeValueAsString(extraction), extraction.confidence());
        reportRepository.save(report);
    }

    private static LabFinding toFinding(LabRow row) {
        String flag = switch (row.flag()) {
            case "H" -> "HIGH";
            case "L" -> "LOW";
            default -> null;
        };
        return new LabFinding(row.test(), row.value(), row.unit(), row.range(), flag);
    }
}
