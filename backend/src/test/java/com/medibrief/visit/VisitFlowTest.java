package com.medibrief.visit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.http.HttpTimeoutException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.audio.transcription.AudioTranscription;
import org.springframework.ai.audio.transcription.AudioTranscriptionPrompt;
import org.springframework.ai.audio.transcription.AudioTranscriptionResponse;
import org.springframework.ai.audio.transcription.TranscriptionModel;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.client.ResourceAccessException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medibrief.agentlog.AgentLog;
import com.medibrief.agentlog.AgentLogService;
import com.medibrief.ai.ProviderBusyException;
import com.medibrief.caselog.CaseEntry;
import com.medibrief.caselog.CaseEntryType;
import com.medibrief.caselog.CaseLogService;
import com.medibrief.report.Confidence;
import com.medibrief.report.Report;
import com.medibrief.report.ReportRepository;
import com.medibrief.report.ReportType;
import com.medibrief.storage.StorageService;
import com.medibrief.support.FakeLlm;
import com.medibrief.support.TestAuth;
import com.medibrief.support.TestAuth.LoggedIn;

/**
 * End-to-end visit flow through the real REST API, with a fake LLM.
 * The fake model looks at the system prompt to know which agent is calling,
 * and replies like that agent would.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class VisitFlowTest {

    private static final String CBC_TEXT = """
            Report type: LAB_REPORT
            Report date: 2026-11-05
            Findings:
            - Haemoglobin: 10.2 g/dL (ref: 12.0 - 15.0) [LOW]
            Extraction confidence: HIGH""";

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired ReportRepository reportRepository;
    @Autowired StorageService storageService;
    @Autowired CaseLogService caseLog;
    @Autowired AgentLogService agentLogService;
    @Autowired JdbcTemplate jdbc;

    // Each agent has its own chat model bean; all three are replaced by mocks that
    // answer like the agent would (see fakeModel). Whisper is mocked separately.
    @MockitoBean(name = "summaryChatModel") ChatModel summaryModel;
    @MockitoBean(name = "followUpChatModel") ChatModel followUpModel;
    @MockitoBean(name = "followUpFallbackChatModel") ChatModel followUpFallbackModel;
    @MockitoBean(name = "formatterChatModel") ChatModel formatterModel;
    @MockitoBean TranscriptionModel whisper;

    /** Scripted follow-up decisions, used in order; when empty the agent says done. */
    private final List<String> followUpReplies = Collections.synchronizedList(new ArrayList<>());
    private final AtomicInteger followUpCalls = new AtomicInteger();
    private volatile String summaryReply;
    private volatile String updateReply;
    private volatile String formatterReply;

    @Test
    void suggestsIndianBrandAndGenericNamesFromTheCatalog() throws Exception {
        String suggestions = "/api/doctor/medication-suggestions";
        LoggedIn doctor = TestAuth.newDoctor(mockMvc, objectMapper);
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM medication_catalog", Integer.class))
                .isGreaterThanOrEqualTo(400);
        mockMvc.perform(get(suggestions).param("q", " DOLO 650 ").header("Authorization", doctor.bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0]").value("Dolo 650"));
        mockMvc.perform(get(suggestions).param("q", "pan d").header("Authorization", doctor.bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0]").value("Pan-D"));
        mockMvc.perform(get(suggestions).param("q", "metfor").header("Authorization", doctor.bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0]").value("Metformin"));
        mockMvc.perform(get(suggestions).param("q", "d").header("Authorization", doctor.bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mockMvc.perform(get(suggestions).param("q", "dolo").header("Authorization", patient.bearer()))
                .andExpect(status().isForbidden());
    }

    @BeforeEach
    void setUp() {
        followUpReplies.clear();
        followUpCalls.set(0);
        summaryReply = """
                {"summary": "- Fever for 3 days [Patient]\\n- Haemoglobin 10.2 g/dL [Report: CBC, 2026-11-05]",
                 "complaintCategory": "fever", "reasoning": "Main complaint is fever."}""";
        updateReply = """
                {"summary": "- Fever for 3 days [Patient]\\n- Chills at night [Answer to Q1]\\n- Haemoglobin 10.2 g/dL [Report: CBC, 2026-11-05]",
                 "reasoning": "Added the answers."}""";
        formatterReply = """
                {"briefing":{"mainProblem":{"title":"Fever","evidence":[{"ref":"description","quote":"fever"}],
                               "details":[{"label":"Duration","value":"3 days","evidence":[{"ref":"description","quote":"for 3 days"}]}]},
                 "symptoms":[{"label":"Night symptoms","value":"Chills","evidence":[{"ref":"answer:1","quote":"Yes, at night."}]},
                             {"label":"Chills","value":"Timing needs confirmation","verify":true,
                               "evidence":[{"ref":"answer:1","quote":"Yes, at night."}]}],
                 "currentMedication":{"items":[{"name":"Paracetamol","frequency":"twice a day",
                                                    "evidence":[{"ref":"answer:2","quote":"Paracetamol 500 mg twice a day."}]}]},
                 "labReports":[{"reportId":987,"name":"Invented report","results":[{"test":"Hb","current":"12 g/dL"}]}]},
                 "reasoning":"Temperature needs confirmation."}""";

        for (ChatModel model : List.of(summaryModel, followUpModel, formatterModel)) {
            when(model.getDefaultOptions()).thenReturn(ChatOptions.builder().build());
            when(model.call(any(Prompt.class))).thenAnswer(inv -> fakeModel(inv.getArgument(0)));
        }
        when(followUpFallbackModel.getDefaultOptions()).thenReturn(ChatOptions.builder().build());
        when(followUpFallbackModel.call(any(Prompt.class))).thenReturn(FakeLlm.reply("not JSON"));
        when(whisper.call(any(AudioTranscriptionPrompt.class))).thenReturn(new AudioTranscriptionResponse(
                new AudioTranscription("I have had fever for three days with chills.")));
    }

    private ChatResponse fakeModel(Prompt prompt) {
        String system = prompt.getSystemMessage().getText();
        if (system.startsWith("You are the Summary Agent")) {
            // The second pass (after the follow-up questions) has its own prompt.
            return FakeLlm.reply(system.contains("SECOND pass") ? updateReply : summaryReply);
        }
        if (system.startsWith("You are the Follow-up Agent")) {
            followUpCalls.incrementAndGet();
            return FakeLlm.reply(followUpReplies.isEmpty()
                    ? "{\"done\": true, \"question\": \"\", \"reasoning\": \"Nothing important is missing.\"}"
                    : followUpReplies.remove(0));
        }
        if (system.startsWith("You are the Formatter Agent")) {
            return FakeLlm.reply(system.contains("using the supplied template")
                    ? "{\"formattedSummary\":\"## Main problem\\nFever\"}" : formatterReply);
        }
        throw new IllegalStateException("Unexpected prompt: " + system.substring(0, 40));
    }

    private static String question(String q) {
        return "{\"done\": false, \"question\": \"" + q + "\", \"reasoning\": \"Not yet known.\"}";
    }

    @Test
    void completedExtractionReplacesPendingSnapshotInFinalBriefing() throws Exception {
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);
        LoggedIn doctor = TestAuth.newDoctor(mockMvc, objectMapper);
        String path = storageService.store("reports", patient.userId(), new byte[]{(byte) 0x89, 'P', 'N', 'G'}, "png");
        Report report = reportRepository.save(new Report(patient.userId(), "cbc.png", "image/png", path));
        long visitId = json(mockMvc.perform(multipart("/api/visits")
                        .param("doctorId", doctor.userId().toString())
                        .param("description", "I have fever for 3 days.")
                        .param("reportIds", report.getId().toString())
                        .header("Authorization", patient.bearer()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REVIEW"))).get("id").asLong();

        report.completeExtraction(ReportType.LAB_REPORT, LocalDate.of(2026, 11, 5), CBC_TEXT, "{}", Confidence.HIGH);
        reportRepository.save(report);
        submitVisit(patient, visitId);

        mockMvc.perform(get("/api/doctor/visits/" + visitId).header("Authorization", doctor.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.briefing.labReports.length()").value(1))
                .andExpect(jsonPath("$.summary.briefing.labReports[0].results[0].current").value("10.2 g/dL"))
                .andExpect(jsonPath("$.summary.briefing.labReports[0].warning").doesNotExist());
        assertThat(caseLog.getEntries(visitId, CaseEntryType.REPORT_EXTRACTION)).extracting(CaseEntry::getContent)
                .satisfiesExactly(first -> assertThat(first).contains("status: PENDING"),
                        second -> assertThat(second).contains("Haemoglobin: 10.2 g/dL"));
    }

    @Test
    void fullVisitLoopFromPatientToDoctor() throws Exception {
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);
        LoggedIn doctor = TestAuth.newDoctor(mockMvc, objectMapper);
        LoggedIn otherDoctor = TestAuth.newDoctor(mockMvc, objectMapper);
        long reportId = extractedReport(patient.userId());
        followUpReplies.add(question("Do you get chills or shivering?"));
        followUpReplies.add(question("Which medicines have you already taken?"));

        // 1. Create the visit: transcript -> summary -> first question
        JsonNode visit = json(mockMvc.perform(multipart("/api/visits")
                        .param("doctorId", doctor.userId().toString())
                        .param("description", "I have fever for 3 days.")
                        .param("reportIds", String.valueOf(reportId))
                        .header("Authorization", patient.bearer()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FOLLOW_UP"))
                .andExpect(jsonPath("$.complaintCategory").value("fever"))
                .andExpect(jsonPath("$.pendingQuestion").value("Do you get chills or shivering?"))
                .andExpect(jsonPath("$.questionsAsked").value(1)));
        long visitId = visit.get("id").asLong();
        mockMvc.perform(get("/api/doctor/visits").header("Authorization", doctor.bearer()))
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(get("/api/doctor/visits/" + visitId).header("Authorization", doctor.bearer()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/doctor/visits/" + visitId + "/agent-logs").header("Authorization", doctor.bearer()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/doctor/reports/" + reportId + "/file").header("Authorization", doctor.bearer()))
                .andExpect(status().isNotFound());

        // 2. Answer -> second question
        answer(patient, visitId, "Yes, at night.")
                .andExpect(jsonPath("$.pendingQuestion").value("Which medicines have you already taken?"));

        // 3. Answer -> agent says done -> the patient's review page
        answer(patient, visitId, "Paracetamol 650 mg.")
                .andExpect(jsonPath("$.status").value("REVIEW"))
                .andExpect(jsonPath("$.pendingQuestion").doesNotExist());
        answer(patient, visitId, "late answer").andExpect(status().isConflict());

        // 4. The review page shows everything the patient told us.
        mockMvc.perform(get("/api/visits/" + visitId + "/review").header("Authorization", patient.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value("I have fever for 3 days."))
                .andExpect(jsonPath("$.answers.length()").value(2))
                .andExpect(jsonPath("$.answers[1].number").value(2))
                .andExpect(jsonPath("$.answers[1].question").value("Which medicines have you already taken?"))
                .andExpect(jsonPath("$.answers[1].answer").value("Paracetamol 650 mg."))
                .andExpect(jsonPath("$.reports[0].id").value(reportId))
                .andExpect(jsonPath("$.editable").value(true));

        // 5. The patient corrects one answer and submits -> Summary Agent pass 2 -> formatter -> READY
        mockMvc.perform(get("/api/doctor/visits/" + visitId).header("Authorization", doctor.bearer()))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/visits/" + visitId + "/submit").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answers\": [{\"number\": 2, \"answer\": \"Paracetamol 500 mg twice a day.\"},"
                                + " {\"number\": 1, \"answer\": \"Yes, at night.\"}]}")
                        .header("Authorization", patient.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"));

        // The append-only case log has every step, in order. Only the changed answer is recorded.
        assertThat(caseLog.getEntries(visitId)).extracting(CaseEntry::getType).containsExactly(
                CaseEntryType.TRANSCRIPT, CaseEntryType.REPORT_EXTRACTION, CaseEntryType.PATIENT_PROFILE, CaseEntryType.INITIAL_SUMMARY,
                CaseEntryType.QUESTION, CaseEntryType.ANSWER,
                CaseEntryType.QUESTION, CaseEntryType.ANSWER,
                CaseEntryType.ANSWER_EDIT, CaseEntryType.SUBMITTED,
                CaseEntryType.UPDATED_SUMMARY, CaseEntryType.FINAL_SUMMARY);
        assertThat(caseLog.getLatest(visitId, CaseEntryType.ANSWER_EDIT)).get()
                .extracting(CaseEntry::getContent).isEqualTo("Q2: Paracetamol 500 mg twice a day.");

        // One agent-log row per LLM call: summary, 3 follow-up turns, summary pass 2, formatter.
        List<AgentLog> logs = agentLogService.forVisit(visitId);
        assertThat(logs).extracting(AgentLog::getAgentName).containsExactly(
                "SummaryAgent", "FollowUpAgent", "FollowUpAgent", "FollowUpAgent", "SummaryAgent", "FormatterAgent");
        assertThat(logs).allMatch(AgentLog::isSuccess);

        // The Follow-up Agent read the initial summary, the patient's words, the report, the
        // earlier answer and the doctor's own fever + general questions.
        assertThat(logs.get(2).getInputText()).contains("INITIAL SUMMARY (from the Summary Agent)")
                .contains("Fever for 3 days [Patient]").contains("I have fever for 3 days.")
                .contains("Haemoglobin: 10.2 g/dL").contains("A1: Yes, at night.")
                .contains("DOCTOR'S OWN QUESTIONS (visit type: Fever)")
                .contains("Did you check your temperature at home?")
                .contains("Are you allergic to any medicine or food?");
        // Pass 2 got every question and answer plus the correction...
        assertThat(logs.get(4).getInputText()).contains("Q2: Which medicines have you already taken?")
                .contains("A2: Paracetamol 500 mg twice a day.").doesNotContain("A2: Paracetamol 650 mg.")
                .contains("corrected the answer to Q2 to: Paracetamol 500 mg twice a day.");
        // ...and the formatter got the complete summary from pass 2.
        assertThat(logs.get(5).getInputText()).contains("COMPLETE SUMMARY", "Chills at night [Answer to Q1]",
                "SUBMITTED FOLLOW-UP ANSWERS", "A2: Paracetamol 500 mg twice a day.")
                .doesNotContain("650 mg");

        // No more changes once the visit is ready.
        mockMvc.perform(post("/api/visits/" + visitId + "/submit").contentType(MediaType.APPLICATION_JSON)
                        .content("{}").header("Authorization", patient.bearer()))
                .andExpect(status().isConflict());

        // The generated warning stays with the symptom, and saved extraction rows supply the lab results.
        mockMvc.perform(get("/api/doctor/visits").param("status", "READY")
                        .param("date", LocalDate.now().toString())
                        .header("Authorization", doctor.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].visitId").value(visitId))
                .andExpect(jsonPath("$[0].submittedAt").exists())
                .andExpect(jsonPath("$[0].chiefComplaint").value("Fever"))
                .andExpect(jsonPath("$[0].hasWarnings").value(true));

        JsonNode doctorDetail = json(mockMvc.perform(get("/api/doctor/visits/" + visitId).header("Authorization", doctor.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summaryTemplateId").value("consultation"))
                .andExpect(jsonPath("$.finalSummary").value(org.hamcrest.Matchers.containsString("Haemoglobin 10.2")))
                .andExpect(jsonPath("$.warnings.length()").value(1))
                .andExpect(jsonPath("$.warnings[0]").value("Chills: Timing needs confirmation"))
                .andExpect(jsonPath("$.summary.briefing.symptoms[0].label").value("Night symptoms"))
                .andExpect(jsonPath("$.summary.briefing.symptoms[0].evidence[0].ref").value("answer:1"))
                .andExpect(jsonPath("$.summary.briefing.currentMedication.items[0].frequency").value("twice a day"))
                .andExpect(jsonPath("$.summary.briefing.currentMedication.items[0].evidence[0].quote")
                        .value("Paracetamol 500 mg twice a day."))
                .andExpect(jsonPath("$.summary.briefing.labReports.length()").value(1))
                .andExpect(jsonPath("$.summary.briefing.labReports[0].reportId").value(reportId))
                .andExpect(jsonPath("$.summary.briefing.labReports[0].results[0].current").value("10.2 g/dL"))
                .andExpect(jsonPath("$.summary.briefing.labReports[0].results[0].range").value("12.0 - 15.0"))
                .andExpect(jsonPath("$.transcript").value("I have fever for 3 days."))
                .andExpect(jsonPath("$.caseLog.length()").value(12))
                .andExpect(jsonPath("$.reports[0].id").value(reportId))
                .andExpect(jsonPath("$.patient.age").value(40)));
        String summaryUrl = "/api/visits/" + visitId + "/summary";
        JsonNode patientSummary = json(mockMvc.perform(get(summaryUrl).header("Authorization", patient.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sections.length()").value(5))
                .andExpect(jsonPath("$.sections[0].title").value("Main problem")));
        assertThat(patientSummary).isEqualTo(doctorDetail.get("summary"));
        LoggedIn otherPatient = TestAuth.newPatient(mockMvc, objectMapper);
        mockMvc.perform(get(summaryUrl).header("Authorization", otherPatient.bearer())).andExpect(status().isNotFound());

        String consultationUrl = "/api/doctor/visits/" + visitId + "/consultation";
        String note = "{\"insights\":\"Reviewed attached report.\",\"medicines\":\"Doctor-entered instructions\"}";
        mockMvc.perform(put(consultationUrl).header("Authorization", otherDoctor.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(note))
                .andExpect(status().isNotFound());
        mockMvc.perform(put(consultationUrl).header("Authorization", patient.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(note))
                .andExpect(status().isForbidden());
        long consultationRevision = json(mockMvc.perform(put(consultationUrl).header("Authorization", doctor.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(note))
                .andExpect(status().isOk()).andExpect(jsonPath("$.savedAt").exists()))
                .get("revision").asLong();
        String structuredNote = """
                {"revision":%d,"insights":"Reviewed attached report.","medicines":"Doctor-entered instructions",
                 "medications":[{"name":"Sample medication","strength":"10 mg","dose":"1 tablet","route":"Oral",
                                 "frequency":"1-0-1","duration":"5 days","instructions":"Documented instructions",
                                 "mealTiming":"AFTER_FOOD"},
                                {"name":"Another medication","dose":"1 tablet","frequency":"Once weekly"}]}
                """.formatted(consultationRevision);
        mockMvc.perform(put(consultationUrl).header("Authorization", doctor.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(structuredNote.replace("1 tablet", " ")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put(consultationUrl).header("Authorization", doctor.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(structuredNote))
                .andExpect(status().isOk()).andExpect(jsonPath("$.medications[0].dose").value("1 tablet"));
        mockMvc.perform(put(consultationUrl).header("Authorization", doctor.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(structuredNote))
                .andExpect(status().isConflict());
        // A client using the existing note payload can update its text without dropping structured entries.
        mockMvc.perform(put(consultationUrl).header("Authorization", doctor.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(note))
                .andExpect(status().isOk()).andExpect(jsonPath("$.medications.length()").value(2));
        mockMvc.perform(get("/api/doctor/visits/" + visitId).header("Authorization", doctor.bearer()))
                .andExpect(jsonPath("$.consultation.insights").value("Reviewed attached report."))
                .andExpect(jsonPath("$.consultation.medicines").value("Doctor-entered instructions"))
                .andExpect(jsonPath("$.consultation.medications[0].strength").value("10 mg"))
                .andExpect(jsonPath("$.consultation.medications[0].duration").value("5 days"))
                .andExpect(jsonPath("$.consultation.medications[0].frequency").value("1-0-1"))
                .andExpect(jsonPath("$.consultation.medications[0].mealTiming").value("AFTER_FOOD"))
                .andExpect(jsonPath("$.consultation.medications[0].instructions").value("Documented instructions"))
                .andExpect(jsonPath("$.consultation.medications[1].frequency").value("Once weekly"))
                .andExpect(jsonPath("$.consultation.medications[1].mealTiming").doesNotExist());
        assertThat(json(mockMvc.perform(get(summaryUrl).header("Authorization", patient.bearer())))).isEqualTo(patientSummary);
        mockMvc.perform(get("/api/doctor/visits/" + visitId + "/agent-logs").header("Authorization", doctor.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(6))
                .andExpect(jsonPath("$[0].agentName").value("SummaryAgent"));
        mockMvc.perform(get("/api/doctor/reports/" + reportId + "/file").header("Authorization", doctor.bearer()))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"));

        // Template preview re-formats the latest visit without changing its case log or AI trace.
        mockMvc.perform(post("/api/doctor/template/preview").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"templateId\": \"consultation\"}")
                        .header("Authorization", doctor.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.visitId").value(visitId))
                .andExpect(jsonPath("$.formattedSummary").isNotEmpty());
        assertThat(caseLog.getEntries(visitId)).hasSize(12);
        assertThat(agentLogService.forVisit(visitId)).hasSize(6);
        mockMvc.perform(post("/api/doctor/template/preview").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"templateId\": \"consultation\"}")
                        .header("Authorization", otherDoctor.bearer()))
                .andExpect(status().isNotFound()); // other doctor has no READY visit

        // Another doctor cannot see this visit or its reports.
        mockMvc.perform(get("/api/doctor/visits/" + visitId).header("Authorization", otherDoctor.bearer()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/doctor/reports/" + reportId + "/file").header("Authorization", otherDoctor.bearer()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/doctor/visits").header("Authorization", otherDoctor.bearer()))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void backendStopsAtMaxQuestionsWithoutAskingTheAgent() throws Exception {
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);
        LoggedIn doctor = TestAuth.newDoctor(mockMvc, objectMapper);
        for (int i = 1; i <= 10; i++) {
            followUpReplies.add(question("Question number " + i + "?"));
        }

        long visitId = createTypedVisit(patient, doctor);
        answer(patient, visitId, "a1").andExpect(jsonPath("$.questionsAsked").value(2));
        answer(patient, visitId, "a2").andExpect(jsonPath("$.questionsAsked").value(3));
        // Max is 3 (test config): the backend stops without a 4th follow-up call.
        answer(patient, visitId, "a3").andExpect(jsonPath("$.status").value("REVIEW"));

        assertThat(followUpCalls.get()).isEqualTo(3);
    }

    @Test
    void voiceDescriptionIsTranscribed() throws Exception {
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);
        LoggedIn doctor = TestAuth.newDoctor(mockMvc, objectMapper);
        // A minimal WAV header is enough: the fake model does the "transcription".
        byte[] wav = new byte[44];
        System.arraycopy("RIFF".getBytes(), 0, wav, 0, 4);
        System.arraycopy("WAVE".getBytes(), 0, wav, 8, 4);

        String body = mockMvc.perform(multipart("/api/visits")
                        .file(new MockMultipartFile("audio", "rec.wav", "audio/wav", wav))
                        .param("doctorId", doctor.userId().toString())
                        .header("Authorization", patient.bearer()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REVIEW")) // agent said done immediately
                .andReturn().getResponse().getContentAsString();
        long visitId = objectMapper.readTree(body).get("id").asLong();

        assertThat(caseLog.getEntries(visitId, CaseEntryType.TRANSCRIPT)).singleElement()
                .extracting(CaseEntry::getContent).isEqualTo("I have had fever for three days with chills.");
        assertThat(agentLogService.forVisit(visitId).get(0).getAgentName()).isEqualTo("Transcriber");

        mockMvc.perform(get("/api/visits/previous-intakes").header("Authorization", patient.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].visitId").value(visitId))
                .andExpect(jsonPath("$[0].hasRecording").value(true))
                .andExpect(jsonPath("$[0].recordingCount").value(1));
        LoggedIn otherPatient = TestAuth.newPatient(mockMvc, objectMapper);
        String recordingUrl = "/api/visits/" + visitId + "/recordings/1";
        mockMvc.perform(get(recordingUrl).header("Authorization", patient.bearer()))
                .andExpect(status().isOk()).andExpect(content().contentType("audio/wav"))
                .andExpect(content().bytes(wav));
        mockMvc.perform(get(recordingUrl).header("Authorization", otherPatient.bearer()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(recordingUrl).header("Authorization", doctor.bearer()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/visits/" + visitId + "/recordings/2").header("Authorization", patient.bearer()))
                .andExpect(status().isNotFound());
        mockMvc.perform(multipart("/api/visits").param("doctorId", doctor.userId().toString())
                        .param("previousVisitId", Long.toString(visitId)).header("Authorization", otherPatient.bearer()))
                .andExpect(status().isNotFound());
        long reusedId = json(mockMvc.perform(multipart("/api/visits").param("doctorId", doctor.userId().toString())
                        .param("previousVisitId", Long.toString(visitId)).header("Authorization", patient.bearer()))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("REVIEW"))).get("id").asLong();
        assertThat(caseLog.getLatest(reusedId, CaseEntryType.TRANSCRIPT)).get()
                .extracting(CaseEntry::getContent).isEqualTo("I have had fever for three days with chills.");
        verify(whisper, times(1)).call(any(AudioTranscriptionPrompt.class));
        submitVisit(patient, reusedId);
        mockMvc.perform(get("/api/doctor/visits/" + reusedId).header("Authorization", doctor.bearer()))
                .andExpect(jsonPath("$.intakeSourceVisitId").value(visitId));
    }

    @Test
    void multipleRecordingsResumeInOrderAndKeepTheSelectedHealthVersions() throws Exception {
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);
        LoggedIn otherPatient = TestAuth.newPatient(mockMvc, objectMapper);
        LoggedIn doctor = TestAuth.newDoctor(mockMvc, objectMapper);
        String healthUrl = "/api/patient/profile/history";
        long firstVersion = json(mockMvc.perform(post(healthUrl).header("Authorization", patient.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"label\":\"Earlier history\",\"profile\":{\"medicalHistory\":\"Earlier history details\"}}"))
                .andExpect(status().isOk())).get("id").asLong();
        long secondVersion = json(mockMvc.perform(post(healthUrl).header("Authorization", patient.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"label\":\"Updated history\",\"profile\":{\"familyHistory\":\"Updated family details\"}}"))
                .andExpect(status().isOk())).get("id").asLong();
        mockMvc.perform(put("/api/patient/profile").header("Authorization", patient.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"knownConditions\":\"Unselected current profile\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(get(healthUrl).header("Authorization", otherPatient.bearer()))
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(get(healthUrl).header("Authorization", doctor.bearer())).andExpect(status().isForbidden());
        mockMvc.perform(multipart("/api/visits").header("Authorization", otherPatient.bearer())
                        .param("doctorId", doctor.userId().toString()).param("description", "Example")
                        .param("healthHistoryIds", Long.toString(firstVersion)))
                .andExpect(status().isNotFound());

        when(whisper.call(any(AudioTranscriptionPrompt.class)))
                .thenReturn(new AudioTranscriptionResponse(new AudioTranscription("First recording transcript")))
                .thenThrow(new IllegalStateException("Temporary transcription failure"))
                .thenReturn(new AudioTranscriptionResponse(new AudioTranscription("Second recording transcript")));
        byte[] wav = "RIFF0000WAVE".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        long reportId = extractedReport(patient.userId());
        long visitId = json(mockMvc.perform(multipart("/api/visits")
                        .file(new MockMultipartFile("audio", "first.wav", "audio/wav", wav))
                        .file(new MockMultipartFile("audio", "second.wav", "audio/wav", wav))
                        .header("Authorization", patient.bearer())
                        .param("doctorId", doctor.userId().toString()).param("reportIds", Long.toString(reportId))
                        .param("includeCurrentProfile", "false")
                        .param("healthHistoryIds", Long.toString(firstVersion), Long.toString(secondVersion)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.canRetry").value(true))).get("id").asLong();
        assertThat(caseLog.getEntries(visitId, CaseEntryType.RECORDING_TRANSCRIPT)).hasSize(1);

        mockMvc.perform(post("/api/visits/" + visitId + "/retry").header("Authorization", patient.bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REVIEW"));
        verify(whisper, times(3)).call(any(AudioTranscriptionPrompt.class));
        mockMvc.perform(get("/api/visits/" + visitId + "/review").header("Authorization", patient.bearer()))
                .andExpect(jsonPath("$.description").value("Recording 1:\nFirst recording transcript\n\nRecording 2:\nSecond recording transcript"))
                .andExpect(jsonPath("$.recordingCount").value(2))
                .andExpect(jsonPath("$.reports.length()").value(1))
                .andExpect(jsonPath("$.sharedHealthHistory[0]").value("Earlier history"))
                .andExpect(jsonPath("$.sharedHealthHistory[1]").value("Updated history"));
        submitVisit(patient, visitId);
        mockMvc.perform(get("/api/doctor/visits/" + visitId).header("Authorization", doctor.bearer()))
                .andExpect(jsonPath("$.patient.knownConditions").doesNotExist())
                .andExpect(jsonPath("$.patient.healthHistoryVersions[0].profile.medicalHistory").value("Earlier history details"));
        assertThat(agentLogService.forVisit(visitId).stream().filter(log -> log.getAgentName().equals("SummaryAgent"))
                .findFirst().orElseThrow().getInputText()).contains("Earlier history details", "Updated family details")
                .doesNotContain("Unselected current profile");
    }

    @Test
    void silentRecordingLetsPatientReturnToAudioInsteadOfOfferingAnEndlessRetry() throws Exception {
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);
        LoggedIn doctor = TestAuth.newDoctor(mockMvc, objectMapper);
        when(whisper.call(any(AudioTranscriptionPrompt.class)))
                .thenReturn(new AudioTranscriptionResponse(new AudioTranscription(" ")));
        byte[] wav = "RIFF0000WAVE".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        mockMvc.perform(multipart("/api/visits")
                        .file(new MockMultipartFile("audio", "silent.wav", "audio/wav", wav))
                        .header("Authorization", patient.bearer())
                        .param("doctorId", doctor.userId().toString()))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.canRetry").value(false));
        mockMvc.perform(get("/api/visits/previous-intakes").header("Authorization", patient.bearer()))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void draftsCanBeReopenedAndDiscardedOnlyByTheirPatient() throws Exception {
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);
        LoggedIn otherPatient = TestAuth.newPatient(mockMvc, objectMapper);
        LoggedIn doctor = TestAuth.newDoctor(mockMvc, objectMapper);
        String clientDraftId = java.util.UUID.randomUUID().toString();
        long id = json(mockMvc.perform(multipart("/api/visits").param("clientDraftId", clientDraftId)
                        .param("doctorId", doctor.userId().toString()).param("description", "Draft visit")
                        .header("Authorization", patient.bearer()))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.submitted").value(false))).get("id").asLong();
        mockMvc.perform(multipart("/api/visits").param("clientDraftId", clientDraftId)
                        .param("doctorId", doctor.userId().toString()).param("description", "Draft visit")
                        .header("Authorization", patient.bearer()))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id));
        mockMvc.perform(get("/api/visits").header("Authorization", patient.bearer()))
                .andExpect(jsonPath("$.length()").value(1));
        mockMvc.perform(get("/api/visits/" + id + "/review").header("Authorization", patient.bearer()))
                .andExpect(jsonPath("$.editable").value(true));
        mockMvc.perform(delete("/api/visits/" + id).header("Authorization", otherPatient.bearer()))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/visits/" + id).header("Authorization", patient.bearer()))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/visits/" + id).header("Authorization", patient.bearer()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/visits").header("Authorization", patient.bearer()))
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(get("/api/visits/previous-intakes").header("Authorization", patient.bearer()))
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(post("/api/visits/" + id + "/submit").contentType(MediaType.APPLICATION_JSON)
                        .content("{}").header("Authorization", patient.bearer()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/doctor/visits").header("Authorization", doctor.bearer()))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void submittedVisitAppearsInTheQueueForTheDayOfSubmissionAndCannotBeDiscarded() throws Exception {
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);
        LoggedIn doctor = TestAuth.newDoctor(mockMvc, objectMapper);
        long id = createTypedVisit(patient, doctor);
        LocalDate yesterday = LocalDate.now().minusDays(1);
        jdbc.update("update visits set created_at = ? where id = ?", yesterday.atTime(12, 0), id);

        submitVisit(patient, id);
        mockMvc.perform(get("/api/doctor/visits").param("date", LocalDate.now().toString())
                        .header("Authorization", doctor.bearer()))
                .andExpect(jsonPath("$[0].visitId").value(id));
        mockMvc.perform(get("/api/doctor/visits").param("date", yesterday.toString())
                        .header("Authorization", doctor.bearer()))
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(delete("/api/visits/" + id).header("Authorization", patient.bearer()))
                .andExpect(status().isConflict());
    }

    @Test
    void failedIntakeSummaryCanBeRetriedByThePatientFromSavedInputs() throws Exception {
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);
        LoggedIn doctor = TestAuth.newDoctor(mockMvc, objectMapper);
        LoggedIn otherDoctor = TestAuth.newDoctor(mockMvc, objectMapper);
        long reportId = extractedReport(patient.userId());
        String workingSummary = summaryReply;
        summaryReply = "Sorry, I cannot help with that.";

        long visitId = json(mockMvc.perform(multipart("/api/visits")
                        .param("doctorId", doctor.userId().toString())
                        .param("description", "I have fever.")
                        .param("reportIds", Long.toString(reportId))
                        .header("Authorization", patient.bearer()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.canRetry").value(true))
                .andExpect(jsonPath("$.failureReason").value(org.hamcrest.Matchers.containsString("SummaryAgent"))))
                .get("id").asLong();
        String doctorRetryPath = "/api/doctor/visits/" + visitId + "/retry";
        mockMvc.perform(post(doctorRetryPath).header("Authorization", otherDoctor.bearer()))
                .andExpect(status().isNotFound());
        mockMvc.perform(post(doctorRetryPath).header("Authorization", doctor.bearer()))
                .andExpect(status().isNotFound());
        mockMvc.perform(post(doctorRetryPath).header("Authorization", patient.bearer()))
                .andExpect(status().isForbidden());

        summaryReply = workingSummary;
        mockMvc.perform(post("/api/visits/" + visitId + "/retry").header("Authorization", patient.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVIEW"))
                .andExpect(jsonPath("$.canRetry").value(false));
        assertThat(caseLog.getEntries(visitId, CaseEntryType.TRANSCRIPT)).hasSize(1);
        assertThat(caseLog.getEntries(visitId, CaseEntryType.PATIENT_PROFILE)).hasSize(1);
        assertThat(caseLog.getEntries(visitId, CaseEntryType.REPORT_EXTRACTION)).hasSize(1);
        assertThat(caseLog.getEntries(visitId, CaseEntryType.INITIAL_SUMMARY)).hasSize(1);
        assertThat(caseLog.getEntries(visitId, CaseEntryType.SUBMITTED)).isEmpty();
    }

    @Test
    void failedVisitCanBeContinuedWithTryAgain() throws Exception {
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);
        LoggedIn doctor = TestAuth.newDoctor(mockMvc, objectMapper);
        followUpReplies.add(question("Do you get chills?"));
        followUpReplies.add("not json at all"); // the agent breaks after the first answer...
        followUpReplies.add("still not json");  // ...and again on the automatic second attempt
        followUpReplies.add(question("Which medicines have you taken?"));

        long visitId = createTypedVisit(patient, doctor);
        answer(patient, visitId, "Yes")
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.canRetry").value(true));

        // Try again: continues from the case log, the earlier answer is kept.
        mockMvc.perform(post("/api/visits/" + visitId + "/retry").header("Authorization", patient.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FOLLOW_UP"))
                .andExpect(jsonPath("$.pendingQuestion").value("Which medicines have you taken?"))
                .andExpect(jsonPath("$.questionsAsked").value(2));
        answer(patient, visitId, "None").andExpect(jsonPath("$.status").value("REVIEW"));

        // A visit that is not failed cannot be "retried".
        mockMvc.perform(post("/api/visits/" + visitId + "/retry").header("Authorization", patient.bearer()))
                .andExpect(status().isConflict());
    }

    @ParameterizedTest
    @ValueSource(strings = {"quota", "unavailable", "timeout", "unreadable"})
    void retryContinuesSavedFollowUpWithQwenWhenDeepSeekFails(String failure) throws Exception {
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);
        LoggedIn doctor = TestAuth.newDoctor(mockMvc, objectMapper);
        followUpReplies.add(question("Do you get chills?"));
        long visitId = createTypedVisit(patient, doctor);
        when(followUpModel.call(any(Prompt.class))).thenAnswer(invocation -> switch (failure) {
            case "quota" -> throw new ProviderBusyException("deepseek", 429, null, "Quota exceeded");
            case "unavailable" -> throw new ProviderBusyException("deepseek", 503, null, "Unavailable");
            case "timeout" -> throw new ResourceAccessException("Connection timed out", new HttpTimeoutException("read"));
            case "unreadable" -> FakeLlm.reply("not JSON");
            default -> throw new AssertionError(failure);
        });
        answer(patient, visitId, "Yes, at night")
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.canRetry").value(true));

        when(followUpFallbackModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            assertThat(prompt.getUserMessage().getText()).contains("A1: Yes, at night");
            return FakeLlm.reply(question("Which medicines have you taken?"));
        });
        mockMvc.perform(post("/api/visits/" + visitId + "/retry").header("Authorization", patient.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FOLLOW_UP"))
                .andExpect(jsonPath("$.pendingQuestion").value("Which medicines have you taken?"))
                .andExpect(jsonPath("$.questionsAsked").value(2));
        assertThat(caseLog.getEntries(visitId, CaseEntryType.ANSWER)).hasSize(1);
        // One successful intake turn plus one DeepSeek attempt for each failed turn, or two for JSON correction.
        verify(followUpModel, times("unreadable".equals(failure) ? 5 : 3)).call(any(Prompt.class));
        List<AgentLog> logs = agentLogService.forVisit(visitId).stream()
                .filter(log -> log.getAgentName().equals("FollowUpAgent")).toList();
        assertThat(logs.get(logs.size() - 2)).satisfies(log -> {
            assertThat(log.getProvider()).isEqualTo("deepseek");
            assertThat(log.isSuccess()).isFalse();
        });
        assertThat(logs.getLast()).satisfies(log -> {
            assertThat(log.getProvider()).isEqualTo("groq");
            assertThat(log.getModel()).isEqualTo("qwen/qwen3.8-27b");
            assertThat(log.isSuccess()).isTrue();
        });
    }

    @Test
    void failureAfterSubmitIsContinuedWithTryAgain() throws Exception {
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);
        LoggedIn doctor = TestAuth.newDoctor(mockMvc, objectMapper);
        long visitId = createTypedVisit(patient, doctor); // agent says done at once -> REVIEW
        formatterReply = "{\"briefing\":{}}";

        mockMvc.perform(post("/api/visits/" + visitId + "/submit").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\": \"I have fever for 5 days, not 3.\"}")
                        .header("Authorization", patient.bearer()))
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.canRetry").value(true))
                .andExpect(jsonPath("$.submitted").value(true)); // the app reopens the review page
        assertThat(caseLog.getLatest(visitId, CaseEntryType.DESCRIPTION_EDIT)).get()
                .extracting(CaseEntry::getContent).isEqualTo("I have fever for 5 days, not 3.");

        // Try again only re-runs the formatter: the complete summary is kept, nothing is asked again.
        formatterReply = """
                {"briefing":{"mainProblem":{"title":"Fever","evidence":[{"ref":"description","quote":"fever"}],
                    "details":[{"label":"Duration","value":"5 days","evidence":[{"ref":"description","quote":"for 5 days"}]}]}}}""";
        mockMvc.perform(post("/api/doctor/visits/" + visitId + "/retry").header("Authorization", doctor.bearer()))
                .andExpect(jsonPath("$.status").value("READY"));
        assertThat(caseLog.getEntries(visitId, CaseEntryType.UPDATED_SUMMARY)).hasSize(1);
        assertThat(agentLogService.forVisit(visitId)).extracting(AgentLog::getAgentName)
                .filteredOn("SummaryAgent"::equals).hasSize(2);
        mockMvc.perform(get("/api/visits/" + visitId + "/review").header("Authorization", patient.bearer()))
                .andExpect(jsonPath("$.description").value("I have fever for 5 days, not 3."))
                .andExpect(jsonPath("$.editable").value(false));
    }

    @Test
    void doctorManagesTheirOwnFollowUpQuestions() throws Exception {
        LoggedIn doctor = TestAuth.newDoctor(mockMvc, objectMapper);
        LoggedIn otherDoctor = TestAuth.newDoctor(mockMvc, objectMapper);
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);

        mockMvc.perform(get("/api/doctor/question-categories").header("Authorization", doctor.bearer()))
                .andExpect(jsonPath("$.length()").value(7))
                .andExpect(jsonPath("$[0].id").value("general"))
                .andExpect(jsonPath("$[1].title").value("Fever"));
        // Every doctor starts with five starter questions.
        mockMvc.perform(get("/api/doctor/questions").header("Authorization", doctor.bearer()))
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$[0].category").value("general"))
                .andExpect(jsonPath("$[3].category").value("fever"));

        String added = mockMvc.perform(post("/api/doctor/questions").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\": \"fever\", \"text\": \"Do you shiver when the fever comes?\"}")
                        .header("Authorization", doctor.bearer()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.category").value("fever"))
                .andReturn().getResponse().getContentAsString();
        long questionId = objectMapper.readTree(added).get("id").asLong();

        mockMvc.perform(put("/api/doctor/questions/" + questionId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\": \"fever\", \"text\": \"Do you shiver or sweat when the fever comes?\"}")
                        .header("Authorization", doctor.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text").value("Do you shiver or sweat when the fever comes?"));
        // Unknown category, empty text, and another doctor's question are refused.
        mockMvc.perform(post("/api/doctor/questions").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\": \"astrology\", \"text\": \"Which star sign are you?\"}")
                        .header("Authorization", doctor.bearer()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/doctor/questions").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\": \"fever\", \"text\": \" \"}")
                        .header("Authorization", doctor.bearer()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(delete("/api/doctor/questions/" + questionId).header("Authorization", otherDoctor.bearer()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/doctor/questions").header("Authorization", patient.bearer()))
                .andExpect(status().isForbidden());

        // The Follow-up Agent gets the doctor's new question in a fever visit.
        createTypedVisit(patient, doctor);
        assertThat(agentLogService.forVisit(lastVisitId(patient))).filteredOn(l -> l.getAgentName().equals("FollowUpAgent"))
                .first().extracting(AgentLog::getInputText).asString()
                .contains("Do you shiver or sweat when the fever comes?");

        mockMvc.perform(delete("/api/doctor/questions/" + questionId).header("Authorization", doctor.bearer()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/doctor/questions").header("Authorization", doctor.bearer()))
                .andExpect(jsonPath("$.length()").value(5));
    }

    @Test
    void inputRulesAreEnforced() throws Exception {
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);
        LoggedIn other = TestAuth.newPatient(mockMvc, objectMapper);
        LoggedIn doctor = TestAuth.newDoctor(mockMvc, objectMapper);
        long othersReport = extractedReport(other.userId());

        // Someone else's report cannot be attached.
        mockMvc.perform(multipart("/api/visits").param("doctorId", doctor.userId().toString())
                        .param("description", "fever").param("reportIds", String.valueOf(othersReport))
                        .header("Authorization", patient.bearer()))
                .andExpect(status().isNotFound());
        // A patient is not a valid doctor.
        mockMvc.perform(multipart("/api/visits").param("doctorId", other.userId().toString())
                        .param("description", "fever").header("Authorization", patient.bearer()))
                .andExpect(status().isBadRequest());
        // Neither audio nor description.
        mockMvc.perform(multipart("/api/visits").param("doctorId", doctor.userId().toString())
                        .header("Authorization", patient.bearer()))
                .andExpect(status().isBadRequest());
        // Another patient cannot read or answer this visit.
        long visitId = createTypedVisit(patient, doctor);
        mockMvc.perform(get("/api/visits/" + visitId).header("Authorization", other.bearer()))
                .andExpect(status().isNotFound());
        answer(other, visitId, "hello").andExpect(status().isNotFound());
    }

    @Test
    void doctorHasOneConsultationTemplate() throws Exception {
        LoggedIn doctor = TestAuth.newDoctor(mockMvc, objectMapper);
        mockMvc.perform(get("/api/doctor/template").header("Authorization", doctor.bearer()))
                .andExpect(jsonPath("$.templateId").value("consultation"))
                .andExpect(jsonPath("$.template").value(org.hamcrest.Matchers.containsString("## Lab reports")));
        mockMvc.perform(get("/api/doctor/templates").header("Authorization", doctor.bearer()))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value("consultation"))
                .andExpect(jsonPath("$[0].selected").value(true))
                .andExpect(jsonPath("$[0].sections[0]").value("Main problem"))
                .andExpect(jsonPath("$[0].sections[2]").value("Current medication"));

        mockMvc.perform(put("/api/doctor/template").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"templateId\": \"consultation\"}")
                        .header("Authorization", doctor.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Consultation summary"));
        mockMvc.perform(get("/api/doctor/template").header("Authorization", doctor.bearer()))
                .andExpect(jsonPath("$.templateId").value("consultation"))
                .andExpect(jsonPath("$.template").value(org.hamcrest.Matchers.startsWith("## Main problem")));

        // Writing a template of your own is not possible (yet): only known ids are accepted.
        mockMvc.perform(put("/api/doctor/template").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"templateId\": \"my-own\", \"template\": \"1. Anything\"}")
                        .header("Authorization", doctor.bearer()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void clarificationsPrecedeFollowUpAndVisitsKeepTheirProfileSnapshot() throws Exception {
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);
        LoggedIn doctor = TestAuth.newDoctor(mockMvc, objectMapper);
        mockMvc.perform(put("/api/patient/profile").header("Authorization", patient.bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"place\":\"Pune\",\"familyHistory\":\"Patient-provided family history\"}"))
                .andExpect(status().isOk());
        summaryReply = """
                {"summary":"Fever","complaintCategory":"fever","reasoning":"Reported fever",
                 "clarificationQuestions":["When did the fever start?"]}""";
        followUpReplies.add(question("Does the fever come and go?"));
        long visitId = createTypedVisit(patient, doctor);
        mockMvc.perform(get("/api/visits/" + visitId).header("Authorization", patient.bearer()))
                .andExpect(jsonPath("$.intakeClarification").value(true))
                .andExpect(jsonPath("$.questionsAsked").value(0));
        assertThat(followUpCalls.get()).isZero();
        answer(patient, visitId, "Yesterday").andExpect(jsonPath("$.intakeClarification").value(false))
                .andExpect(jsonPath("$.pendingQuestion").value("Does the fever come and go?"))
                .andExpect(jsonPath("$.questionsAsked").value(1));
        mockMvc.perform(put("/api/patient/profile").header("Authorization", patient.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"place\":\"Mumbai\"}"))
                .andExpect(status().isOk());
        long nextVisit = createTypedVisit(patient, doctor);
        answer(patient, visitId, "Comes and goes").andExpect(jsonPath("$.status").value("REVIEW"));
        answer(patient, nextVisit, "Today").andExpect(jsonPath("$.status").value("REVIEW"));
        submitVisit(patient, visitId);
        submitVisit(patient, nextVisit);
        mockMvc.perform(get("/api/doctor/visits/" + visitId).header("Authorization", doctor.bearer()))
                .andExpect(jsonPath("$.patient.place").value("Pune"))
                .andExpect(jsonPath("$.patient.familyHistory").value("Patient-provided family history"));
        mockMvc.perform(get("/api/doctor/visits/" + nextVisit).header("Authorization", doctor.bearer()))
                .andExpect(jsonPath("$.patient.place").value("Mumbai"));
    }

    // ---- helpers ----

    private void submitVisit(LoggedIn patient, long id) throws Exception {
        mockMvc.perform(post("/api/visits/" + id + "/submit").contentType(MediaType.APPLICATION_JSON)
                        .content("{}").header("Authorization", patient.bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.submitted").value(true));
    }

    private long createTypedVisit(LoggedIn patient, LoggedIn doctor) throws Exception {
        return json(mockMvc.perform(multipart("/api/visits")
                        .param("doctorId", doctor.userId().toString())
                        .param("description", "I have fever for 3 days.")
                        .header("Authorization", patient.bearer()))
                .andExpect(status().isCreated())).get("id").asLong();
    }

    private long lastVisitId(LoggedIn patient) throws Exception {
        return json(mockMvc.perform(get("/api/visits").header("Authorization", patient.bearer())))
                .get(0).get("id").asLong();
    }

    private org.springframework.test.web.servlet.ResultActions answer(LoggedIn patient, long visitId, String text)
            throws Exception {
        MockHttpServletRequestBuilder request = post("/api/visits/" + visitId + "/answers")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(java.util.Map.of("answerText", text)))
                .header("Authorization", patient.bearer());
        return mockMvc.perform(request);
    }

    /** A report whose extraction is already done (as if the vision model had read it). */
    private long extractedReport(Long patientId) {
        String path = storageService.store("reports", patientId, new byte[]{(byte) 0x89, 'P', 'N', 'G'}, "png");
        Report report = new Report(patientId, "cbc.png", "image/png", path);
        report.completeExtraction(ReportType.LAB_REPORT, LocalDate.of(2026, 11, 5), CBC_TEXT, "{}", Confidence.HIGH);
        return reportRepository.save(report).getId();
    }

    private JsonNode json(org.springframework.test.web.servlet.ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
