package com.medibrief.question;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.medibrief.question.DoctorQuestionService.Question;
import com.medibrief.security.AuthUser;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The doctor's own follow-up questions (role DOCTOR, under /api/doctor/**). */
@RestController
@RequestMapping("/api/doctor")
public class DoctorQuestionController {

    public record QuestionRequest(@NotBlank @Size(max = 50) String category,
                                  @NotBlank @Size(max = 300) String text) {
    }

    private final DoctorQuestionService service;

    public DoctorQuestionController(DoctorQuestionService service) {
        this.service = service;
    }

    @GetMapping("/question-categories")
    public List<QuestionCategory> categories() {
        return QuestionCategory.ALL;
    }

    @GetMapping("/questions")
    public List<Question> list(@AuthenticationPrincipal AuthUser user) {
        return service.list(user.id());
    }

    @PostMapping("/questions")
    @ResponseStatus(HttpStatus.CREATED)
    public Question add(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody QuestionRequest body) {
        return service.add(user.id(), body.category(), body.text());
    }

    @PutMapping("/questions/{id}")
    public Question update(@AuthenticationPrincipal AuthUser user, @PathVariable Long id,
                           @Valid @RequestBody QuestionRequest body) {
        return service.update(user.id(), id, body.category(), body.text());
    }

    @DeleteMapping("/questions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        service.delete(user.id(), id);
    }
}
