package com.medibrief.report;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.medibrief.report.dto.ReportDetailDto;
import com.medibrief.report.dto.ReportDto;
import com.medibrief.security.AuthUser;

/** Patient endpoints for the report history (role PATIENT). */
@RestController
@RequestMapping("/api/reports")
public class ReportController {

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    /** Returns 202 Accepted: the file is saved, extraction continues in the background. */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ReportDto upload(@AuthenticationPrincipal AuthUser user, @RequestParam("file") MultipartFile file,
                            @RequestParam(required = false) Report.IntakeCategory intakeCategory) {
        return reportService.upload(user.id(), file, intakeCategory);
    }

    @GetMapping
    public List<ReportDto> myReports(@AuthenticationPrincipal AuthUser user) {
        return reportService.listForPatient(user.id());
    }

    @GetMapping("/{id}")
    public ReportDetailDto getReport(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return reportService.getForPatient(user.id(), id);
    }

    @GetMapping("/{id}/file")
    public ResponseEntity<Resource> getFile(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return toResponse(reportService.getFileForPatient(user.id(), id));
    }

    /** Sends a file so the browser/app shows it inline. Also used by the doctor endpoints. */
    public static ResponseEntity<Resource> toResponse(ReportFile file) {
        String disposition = ContentDisposition.inline()
                .filename(file.filename(), StandardCharsets.UTF_8)
                .build()
                .toString();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition)
                .body(file.content());
    }
}
