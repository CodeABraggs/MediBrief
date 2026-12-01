package com.medibrief.question;

import java.util.LinkedHashSet;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.medibrief.common.ApiException;

/**
 * The doctor's own follow-up questions. Nothing about follow-up questions is hard-coded:
 * every doctor starts with five starter questions and can add, change or delete them.
 */
@Service
public class DoctorQuestionService {

    /** Keeps the Follow-up Agent's prompt small. */
    public static final int MAX_QUESTIONS_PER_DOCTOR = 60;

    /** What a new doctor starts with (category, question). */
    static final List<String[]> STARTER_QUESTIONS = List.of(
            new String[]{QuestionCategory.GENERAL,
                    "Since when have you had this problem, and is it getting better, worse or staying the same?"},
            new String[]{QuestionCategory.GENERAL,
                    "Which medicines are you taking now, including any you bought without a prescription?"},
            new String[]{QuestionCategory.GENERAL, "Are you allergic to any medicine or food?"},
            new String[]{"fever", "Did you check your temperature at home? What was the highest reading?"},
            new String[]{"diabetes-follow-up",
                    "What were your last sugar readings at home, and were they before or after food?"});

    public record Question(Long id, String category, String text) {
        static Question from(DoctorQuestion q) {
            return new Question(q.getId(), q.getCategory(), q.getText());
        }
    }

    private final DoctorQuestionRepository repository;

    public DoctorQuestionService(DoctorQuestionRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public void addStarterQuestions(Long doctorId) {
        for (String[] q : STARTER_QUESTIONS) {
            repository.save(new DoctorQuestion(doctorId, q[0], q[1]));
        }
    }

    @Transactional(readOnly = true)
    public List<Question> list(Long doctorId) {
        return repository.findByDoctorIdOrderByIdAsc(doctorId).stream().map(Question::from).toList();
    }

    /** The questions for a visit of this category: the category's own, then the general ones. */
    @Transactional(readOnly = true)
    public List<Question> forVisit(Long doctorId, String categoryId) {
        String category = QuestionCategory.findOrGeneral(categoryId).id();
        List<Question> questions = repository.findByDoctorIdAndCategoryInOrderByIdAsc(doctorId,
                new LinkedHashSet<>(List.of(category, QuestionCategory.GENERAL))).stream().map(Question::from).toList();
        // The specific questions first: they matter most for this complaint.
        return java.util.stream.Stream.concat(
                questions.stream().filter(q -> !q.category().equals(QuestionCategory.GENERAL)),
                questions.stream().filter(q -> q.category().equals(QuestionCategory.GENERAL))).toList();
    }

    @Transactional
    public Question add(Long doctorId, String categoryId, String text) {
        if (repository.findByDoctorIdOrderByIdAsc(doctorId).size() >= MAX_QUESTIONS_PER_DOCTOR) {
            throw ApiException.badRequest("You can have at most " + MAX_QUESTIONS_PER_DOCTOR
                    + " questions. Delete one first.");
        }
        return Question.from(repository.save(new DoctorQuestion(doctorId, category(categoryId), clean(text))));
    }

    @Transactional
    public Question update(Long doctorId, Long questionId, String categoryId, String text) {
        DoctorQuestion question = owned(doctorId, questionId);
        question.change(category(categoryId), clean(text));
        return Question.from(repository.save(question));
    }

    @Transactional
    public void delete(Long doctorId, Long questionId) {
        repository.delete(owned(doctorId, questionId));
    }

    private DoctorQuestion owned(Long doctorId, Long questionId) {
        return repository.findById(questionId)
                .filter(q -> q.getDoctorId().equals(doctorId))
                .orElseThrow(() -> ApiException.notFound("Question not found"));
    }

    private static String category(String categoryId) {
        return QuestionCategory.find(categoryId)
                .orElseThrow(() -> ApiException.badRequest("Unknown category: " + categoryId))
                .id();
    }

    private static String clean(String text) {
        String oneLine = text == null ? "" : text.strip().replaceAll("\\s+", " ");
        if (oneLine.length() < 5) {
            throw ApiException.badRequest("Please write the question (at least 5 characters)");
        }
        return oneLine;
    }
}
