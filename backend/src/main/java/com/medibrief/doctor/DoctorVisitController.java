package com.medibrief.doctor;

import java.time.LocalDate;
import java.util.List;

import org.springframework.core.io.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.medibrief.doctor.dto.DoctorDtos.AgentLogDto;
import com.medibrief.doctor.dto.DoctorDtos.Consultation;
import com.medibrief.doctor.dto.DoctorDtos.ConsultationInput;
import com.medibrief.doctor.dto.DoctorDtos.ConsultationStatus;
import com.medibrief.doctor.dto.DoctorDtos.ConsultationStatusInput;
import com.medibrief.doctor.dto.DoctorDtos.PreviewDto;
import com.medibrief.doctor.dto.DoctorDtos.QueueItem;
import com.medibrief.doctor.dto.DoctorDtos.TemplateChoice;
import com.medibrief.doctor.dto.DoctorDtos.TemplateDto;
import com.medibrief.doctor.dto.DoctorDtos.TemplateOption;
import com.medibrief.doctor.dto.DoctorDtos.VisitDetail;
import com.medibrief.report.ReportController;
import com.medibrief.security.AuthUser;
import com.medibrief.visit.VisitStatus;

import jakarta.validation.Valid;

/** Doctor endpoints (role DOCTOR). */
@RestController
@RequestMapping("/api/doctor")
public class DoctorVisitController {

    private final DoctorVisitService doctorVisitService;

    public DoctorVisitController(DoctorVisitService doctorVisitService) {
        this.doctorVisitService = doctorVisitService;
    }

    /** e.g. /api/doctor/visits?status=READY&date=2026-11-08 (both optional) */
    @GetMapping("/visits")
    public List<QueueItem> queue(@AuthenticationPrincipal AuthUser user,
                                 @RequestParam(required = false) VisitStatus status,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                                 LocalDate date) {
        return doctorVisitService.queue(user.id(), status, date);
    }

    @GetMapping("/visits/{id}")
    public VisitDetail visit(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return doctorVisitService.detail(user.id(), id);
    }

    @PutMapping("/visits/{id}/consultation")
    public Consultation saveConsultation(@AuthenticationPrincipal AuthUser user, @PathVariable Long id,
                                         @Valid @RequestBody ConsultationInput input) {
        return doctorVisitService.saveConsultation(user.id(), id, input);
    }

    @PutMapping("/visits/{id}/consultation-status")
    public ConsultationStatus setConsultationSeen(@AuthenticationPrincipal AuthUser user, @PathVariable Long id,
                                                   @Valid @RequestBody ConsultationStatusInput input) {
        return doctorVisitService.setConsultationSeen(user.id(), id, input.seen());
    }

    @PostMapping("/visits/{id}/retry")
    public VisitDetail retry(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        doctorVisitService.retry(user.id(), id);
        return doctorVisitService.detail(user.id(), id);
    }

    @GetMapping("/visits/{id}/agent-logs")
    public List<AgentLogDto> agentLogs(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return doctorVisitService.agentLogs(user.id(), id);
    }

    @GetMapping("/reports/{id}/file")
    public ResponseEntity<Resource> reportFile(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return ReportController.toResponse(doctorVisitService.reportFile(user.id(), id));
    }

    /** The predefined summary templates the doctor can choose from. */
    @GetMapping("/templates")
    public List<TemplateOption> templates(@AuthenticationPrincipal AuthUser user) {
        return doctorVisitService.templateOptions(user.id());
    }

    @GetMapping("/template")
    public TemplateDto getTemplate(@AuthenticationPrincipal AuthUser user) {
        return doctorVisitService.getTemplate(user.id());
    }

    /** Body: { "templateId": "sectioned" }. Only predefined templates can be chosen. */
    @PutMapping("/template")
    public TemplateDto chooseTemplate(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody TemplateChoice body) {
        return doctorVisitService.chooseTemplate(user.id(), body.templateId());
    }

    /** Runs the Formatter Agent on the latest READY visit with the given template. Nothing is saved. */
    @PostMapping("/template/preview")
    public PreviewDto previewTemplate(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody TemplateChoice body) {
        return doctorVisitService.previewTemplate(user.id(), body.templateId());
    }
}
