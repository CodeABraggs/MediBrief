package com.medibrief.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.util.List;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.medibrief.agentlog.AgentLog;
import com.medibrief.agentlog.AgentLogService;
import com.medibrief.seed.SyntheticReportImages;
import com.medibrief.seed.SyntheticReportImages.LabRow;
import com.medibrief.support.FakeLlm;
import com.medibrief.support.TestAuth;
import com.medibrief.support.TestAuth.LoggedIn;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReportFlowTest {

    /** What the fake vision model "reads" from every report. */
    private static final String EXTRACTION_JSON = """
            {
              "reportType": "LAB_REPORT",
              "reportDate": "2026-11-05",
              "labName": "CarePlus Labs",
              "findings": [
                {"test": "Haemoglobin", "value": "10.2", "unit": "g/dL", "referenceRange": "12.0 - 15.0", "flag": "LOW"},
                {"test": "Platelet Count", "value": "2.4", "unit": "lakh/cu mm", "referenceRange": "1.5 - 4.5", "flag": null}
              ],
              "medications": [
                {"name": "Glimepiride", "dose": "1 mg", "frequency": "once a day", "confidence": "LOW"}
              ],
              "otherText": null,
              "confidence": "MEDIUM"
            }
            """;

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired ReportRepository reportRepository;
    @Autowired AgentLogService agentLogService;

    /** Replaces the real OpenAI model. ChatClient still runs for real on top of it. */
    /** Replaces Gemini's vision model. The real ChatClient and AgentCall run on top of it. */
    @MockitoBean(name = "reportExtractionChatModel") ChatModel chatModel;

    @BeforeEach
    void setUp() {
        when(chatModel.getDefaultOptions()).thenReturn(ChatOptions.builder().build());
    }

    @Test
    void uploadedImageIsExtractedInTheBackground() throws Exception {
        when(chatModel.call(any(Prompt.class))).thenReturn(FakeLlm.reply(EXTRACTION_JSON));
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);

        long reportId = upload(patient, "cbc.png", labImage());
        Report report = awaitExtractionFinished(reportId);

        assertThat(report.getExtractionStatus()).isEqualTo(ExtractionStatus.DONE);
        assertThat(report.getReportType()).isEqualTo(ReportType.LAB_REPORT);
        assertThat(report.getReportDate()).hasToString("2026-11-05");
        assertThat(report.getExtractionConfidence()).isEqualTo(Confidence.MEDIUM);
        assertThat(report.getExtractedText())
                .contains("- Haemoglobin: 10.2 g/dL (ref: 12.0 - 15.0) [LOW]")
                .contains("- Glimepiride 1 mg, once a day [UNCERTAIN");

        // The image itself was sent to the model.
        Prompt prompt = capturedPrompt();
        List<Media> media = prompt.getUserMessage().getMedia();
        assertThat(media).hasSize(1);
        assertThat(media.get(0).getMimeType().toString()).isEqualTo("image/png");

        // Exactly one agent-log row, marked successful.
        List<AgentLog> logs = agentLogService.forReport(reportId);
        assertThat(logs).hasSize(1);
        assertThat(logs.get(0).isSuccess()).isTrue();
        assertThat(logs.get(0).getAgentName()).isEqualTo("ReportExtractor");

        // The patient can see the details and download the original.
        mockMvc.perform(get("/api/reports/" + reportId).header("Authorization", patient.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.extractionStatus").value("DONE"))
                .andExpect(jsonPath("$.extractedText").isNotEmpty());
        mockMvc.perform(get("/api/reports/" + reportId + "/file").header("Authorization", patient.bearer()))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"));
    }

    @Test
    void pdfPagesAreRenderedToImages() throws Exception {
        when(chatModel.call(any(Prompt.class))).thenReturn(FakeLlm.reply(EXTRACTION_JSON));
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);

        long reportId = upload(patient, "report.pdf", twoPagePdf());
        assertThat(awaitExtractionFinished(reportId).getExtractionStatus()).isEqualTo(ExtractionStatus.DONE);

        List<Media> media = capturedPrompt().getUserMessage().getMedia();
        assertThat(media).hasSize(2);
        assertThat(media).allSatisfy(m -> assertThat(m.getMimeType().toString()).isEqualTo("image/png"));
    }

    @Test
    void modelErrorMarksReportFailedAndIsLogged() throws Exception {
        when(chatModel.call(any(Prompt.class))).thenThrow(new RuntimeException("OpenAI is down"));
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);

        long reportId = upload(patient, "cbc.png", labImage());
        Report report = awaitExtractionFinished(reportId);

        assertThat(report.getExtractionStatus()).isEqualTo(ExtractionStatus.FAILED);
        assertThat(report.getExtractionError()).contains("OpenAI is down");
        assertThat(report.getExtractedText()).isNull();
        assertThat(agentLogService.forReport(reportId)).singleElement()
                .satisfies(log -> assertThat(log.isSuccess()).isFalse());
    }

    @Test
    void unreadableAnswerIsRetriedOnce() throws Exception {
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(FakeLlm.reply("Sure! First, let me look at the report..."))
                .thenReturn(FakeLlm.reply(EXTRACTION_JSON));
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);

        long reportId = upload(patient, "cbc.png", labImage());
        assertThat(awaitExtractionFinished(reportId).getExtractionStatus()).isEqualTo(ExtractionStatus.DONE);
        assertThat(capturedPrompt().getUserMessage().getText()).contains("Return valid JSON only");
    }

    @Test
    void nonMedicalFileTypesAreRejected() throws Exception {
        LoggedIn patient = TestAuth.newPatient(mockMvc, objectMapper);
        // Claims to be an image, but the bytes are plain text.
        MockMultipartFile fake = new MockMultipartFile("file", "virus.png", "image/png", "hello".getBytes());

        mockMvc.perform(multipart("/api/reports").file(fake).header("Authorization", patient.bearer()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void patientsCannotSeeEachOthersReports() throws Exception {
        when(chatModel.call(any(Prompt.class))).thenReturn(FakeLlm.reply(EXTRACTION_JSON));
        LoggedIn owner = TestAuth.newPatient(mockMvc, objectMapper);
        LoggedIn other = TestAuth.newPatient(mockMvc, objectMapper);
        long reportId = upload(owner, "cbc.png", labImage());

        mockMvc.perform(get("/api/reports/" + reportId).header("Authorization", other.bearer()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/reports/" + reportId + "/file").header("Authorization", other.bearer()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/reports").header("Authorization", other.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(get("/api/reports").header("Authorization", owner.bearer()))
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void doctorsCannotUseThePatientReportEndpoints() throws Exception {
        LoggedIn doctor = TestAuth.newDoctor(mockMvc, objectMapper);
        MockMultipartFile file = new MockMultipartFile("file", "cbc.png", "image/png", labImage());

        mockMvc.perform(multipart("/api/reports").file(file).header("Authorization", doctor.bearer()))
                .andExpect(status().isForbidden());
    }

    // ---- helpers ----

    private long upload(LoggedIn patient, String filename, byte[] bytes) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", filename, "application/octet-stream", bytes);
        String json = mockMvc.perform(multipart("/api/reports").file(file).header("Authorization", patient.bearer()))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.originalFilename").value(filename))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("id").asLong();
    }

    private Report awaitExtractionFinished(long reportId) {
        await().atMost(Duration.ofSeconds(10)).until(() ->
                reportRepository.findById(reportId).orElseThrow().getExtractionStatus() != ExtractionStatus.PENDING);
        return reportRepository.findById(reportId).orElseThrow();
    }

    private Prompt capturedPrompt() {
        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, atLeastOnce()).call(captor.capture());
        return captor.getValue();
    }

    private static byte[] labImage() {
        return SyntheticReportImages.labReport("CarePlus Labs", "Test Patient", "05-11-2026", "CBC",
                List.of(new LabRow("Haemoglobin", "10.2", "g/dL", "12.0 - 15.0", "L")));
    }

    private static byte[] twoPagePdf() throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage());
            doc.addPage(new PDPage());
            doc.save(out);
            return out.toByteArray();
        }
    }
}
