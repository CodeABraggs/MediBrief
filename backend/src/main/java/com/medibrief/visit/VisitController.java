package com.medibrief.visit;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.medibrief.security.AuthUser;
import com.medibrief.visit.dto.AnswerRequest;
import com.medibrief.visit.dto.ReviewDtos.ReviewDto;
import com.medibrief.visit.dto.ReviewDtos.SubmitRequest;
import com.medibrief.visit.dto.VisitDto;
import com.medibrief.visit.dto.VisitDto.PreviousIntake;
import com.medibrief.visit.dto.VisitSummary;

import jakarta.validation.Valid;

/**
 * Patient visit endpoints (role PATIENT).
 *
 * The AI work runs inside these requests (synchronous MVP), so a request can take
 * tens of seconds. The app shows a "please wait" screen and can also poll
 * GET /api/visits/{id} to watch the status change.
 */
@RestController
@RequestMapping("/api/visits")
public class VisitController {

    private final VisitService visitService;

    public VisitController(VisitService visitService) {
        this.visitService = visitService;
    }

    /** Multipart intake with exactly one description source and optional report IDs. */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public VisitDto create(@AuthenticationPrincipal AuthUser user,
                           @RequestParam Long doctorId,
                           @RequestParam(required = false) List<MultipartFile> audio,
                           @RequestParam(required = false) String description,
                           @RequestParam(required = false) List<Long> reportIds,
                           @RequestParam(required = false) Long previousVisitId,
                           @RequestParam(required = false) Boolean includeCurrentProfile,
                           @RequestParam(required = false) List<Long> healthHistoryIds,
                           @RequestParam(required = false) UUID clientDraftId) {
        return visitService.createVisit(user.id(), doctorId, audio, description, reportIds, previousVisitId,
                includeCurrentProfile, healthHistoryIds, clientDraftId);
    }

    @GetMapping
    public List<VisitDto> myVisits(@AuthenticationPrincipal AuthUser user) {
        return visitService.listForPatient(user.id());
    }

    @GetMapping("/{id}")
    public VisitDto get(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return visitService.getForPatient(user.id(), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void discardDraft(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        visitService.discardDraft(user.id(), id);
    }

    @GetMapping("/previous-intakes")
    public List<PreviousIntake> previousIntakes(@AuthenticationPrincipal AuthUser user) {
        return visitService.previousIntakes(user.id());
    }

    @GetMapping("/{id}/recordings/{number}")
    public ResponseEntity<Resource> recording(@AuthenticationPrincipal AuthUser user,
                                              @PathVariable Long id, @PathVariable int number) {
        var recording = visitService.recording(user.id(), id, number);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(recording.contentType())).body(recording.content());
    }

    @GetMapping("/{id}/summary")
    public VisitSummary summary(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return visitService.summary(user.id(), id);
    }

    /** Typed answer: JSON { "answerText": "..." } */
    @PostMapping(value = "/{id}/answers", consumes = MediaType.APPLICATION_JSON_VALUE)
    public VisitDto answerByText(@AuthenticationPrincipal AuthUser user, @PathVariable Long id,
                                 @Valid @RequestBody AnswerRequest request) {
        return visitService.answer(user.id(), id, request.answerText(), null);
    }

    /** Spoken answer: multipart with an "audio" file. */
    @PostMapping(value = "/{id}/answers", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public VisitDto answerByVoice(@AuthenticationPrincipal AuthUser user, @PathVariable Long id,
                                  @RequestParam MultipartFile audio) {
        return visitService.answer(user.id(), id, null, audio);
    }

    /** Everything the patient told us, to check before submitting. */
    @GetMapping("/{id}/review")
    public ReviewDto review(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return visitService.review(user.id(), id);
    }

    /** JSON { "description": "...", "answers": [{"number": 2, "answer": "..."}] }; both optional. */
    @PostMapping(value = "/{id}/submit", consumes = MediaType.APPLICATION_JSON_VALUE)
    public VisitDto submit(@AuthenticationPrincipal AuthUser user, @PathVariable Long id,
                           @Valid @RequestBody(required = false) SubmitRequest request) {
        return visitService.submit(user.id(), id, request);
    }

    /** Continue a visit that failed part-way (e.g. the AI service was busy). */
    @PostMapping("/{id}/retry")
    public VisitDto retry(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return visitService.retry(user.id(), id);
    }
}
