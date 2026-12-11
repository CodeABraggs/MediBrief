package com.medibrief.report;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.medibrief.common.ApiException;
import com.medibrief.report.dto.ReportDetailDto;
import com.medibrief.report.Report.IntakeCategory;
import com.medibrief.report.dto.ReportDto;
import com.medibrief.report.extraction.ReportExtractionService;
import com.medibrief.storage.FileTypeDetector;
import com.medibrief.storage.FileTypeDetector.FileType;
import com.medibrief.storage.StorageService;

/** Upload and read a patient's report history. Patients only ever see their own reports. */
@Service
public class ReportService {

    private final ReportRepository reportRepository;
    private final StorageService storageService;
    private final ReportExtractionService extractionService;

    public ReportService(ReportRepository reportRepository, StorageService storageService,
                         ReportExtractionService extractionService) {
        this.reportRepository = reportRepository;
        this.storageService = storageService;
        this.extractionService = extractionService;
    }

    /**
     * Saves the file, creates the report with status PENDING, and starts extraction
     * in the background. Not @Transactional on purpose: the report row must be
     * committed before the background thread tries to read it.
     */
    public ReportDto upload(Long patientId, MultipartFile file, IntakeCategory intakeCategory) {
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("Please choose a file to upload");
        }
        byte[] bytes = readBytes(file);
        FileType type = FileTypeDetector.detectReport(bytes);
        if (type == null) {
            throw ApiException.badRequest("Only images (JPG, PNG, WEBP) and PDF files are allowed");
        }

        String storagePath = storageService.store("reports", patientId, bytes, type.extension());
        Report report = reportRepository.save(
                new Report(patientId, cleanFilename(file.getOriginalFilename(), type), type.mimeType(), storagePath, intakeCategory));

        extractionService.extractAsync(report.getId());
        return ReportDto.from(report);
    }

    @Transactional(readOnly = true)
    public List<ReportDto> listForPatient(Long patientId) {
        return reportRepository.findByPatientIdOrderByUploadedAtDesc(patientId).stream()
                .map(ReportDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public ReportDetailDto getForPatient(Long patientId, Long reportId) {
        return ReportDetailDto.from(getOwnedReport(patientId, reportId));
    }

    @Transactional(readOnly = true)
    public ReportFile getFileForPatient(Long patientId, Long reportId) {
        return toFile(getOwnedReport(patientId, reportId));
    }

    public ReportFile toFile(Report report) {
        return new ReportFile(storageService.load(report.getStoragePath()),
                report.getContentType(), report.getOriginalFilename());
    }

    /**
     * Returns the report only if it belongs to this patient. Someone else's report
     * gives "not found" (not "forbidden"), so we don't reveal that it exists.
     */
    @Transactional(readOnly = true)
    public Report getOwnedReport(Long patientId, Long reportId) {
        return reportRepository.findById(reportId)
                .filter(r -> r.getPatientId().equals(patientId))
                .orElseThrow(() -> ApiException.notFound("Report not found"));
    }

    private static byte[] readBytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read upload", e);
        }
    }

    /** Keeps only the file's own name (no folders), with a sensible fallback. */
    private static String cleanFilename(String original, FileType type) {
        if (original == null || original.isBlank()) {
            return "report." + type.extension();
        }
        String name = original.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).strip();
        if (name.isEmpty()) {
            name = "report." + type.extension();
        }
        return name.length() > 200 ? name.substring(name.length() - 200) : name;
    }
}
