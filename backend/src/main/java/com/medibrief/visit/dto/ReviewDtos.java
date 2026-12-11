package com.medibrief.visit.dto;

import java.util.List;

import com.medibrief.report.dto.ReportDto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** The patient's review page: everything they told us, before they submit it to the doctor. */
public final class ReviewDtos {

    private ReviewDtos() {
    }

    /** number is 1-based: the first follow-up question is number 1. */
    public record ReviewAnswer(int number, String question, String answer) {
    }

    /**
     * @param description the patient's description (the transcript of their voice note, or what they typed)
     * @param editable    true while the visit waits for the review (status REVIEW)
     */
    public record ReviewDto(Long visitId, String doctorName, String description, List<ReviewAnswer> answers,
                            List<ReportDto> reports, List<String> sharedHealthHistory, int recordingCount, boolean editable) {
    }

    public record AnswerChange(@NotNull Integer number, @Size(max = 2000) String answer) {
    }

    /** Submit, with any changes the patient made. Fields left out mean "unchanged". */
    public record SubmitRequest(String description, @Valid List<AnswerChange> answers) {
    }
}
