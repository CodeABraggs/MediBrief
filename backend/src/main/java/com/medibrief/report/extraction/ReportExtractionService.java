package com.medibrief.report.extraction;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.content.Media;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeType;
import org.springframework.util.MimeTypeUtils;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.medibrief.ai.AgentCall;
import com.medibrief.ai.PromptLoader;
import com.medibrief.config.AiProperties;
import com.medibrief.report.Confidence;
import com.medibrief.report.ExtractionStatus;
import com.medibrief.report.Report;
import com.medibrief.report.ReportRepository;
import com.medibrief.report.ReportType;
import com.medibrief.storage.FileTypeDetector;
import com.medibrief.storage.StorageService;

/**
 * Reads an uploaded report or prescription with Gemini's vision model and stores the result.
 *
 * Images are sent as base64 data URLs in the OpenAI-compatible message format; each PDF
 * page is first rendered to a PNG with Apache PDFBox (at most the first 5 pages).
 * Runs in the background (@Async) so the patient's upload returns immediately.
 */
@Service
public class ReportExtractionService {

    public static final String AGENT_NAME = "ReportExtractor";
    private static final String PROMPT = "report-extraction.md";
    private static final Logger log = LoggerFactory.getLogger(ReportExtractionService.class);
    private static final String USER_INSTRUCTION =
            "Extract the information from this medical document. If there are several images, "
                    + "they are consecutive pages of the same document.";

    private final AgentCall agentCall;
    private final ChatClient client;
    private final AiProperties.Agent settings;
    private final PromptLoader prompts;
    private final ReportRepository reportRepository;
    private final StorageService storageService;
    private final ObjectMapper objectMapper;
    private final int maxPdfPages;

    public ReportExtractionService(AgentCall agentCall,
                                   @Qualifier("reportExtractionChatClient") ChatClient client,
                                   AiProperties ai, PromptLoader prompts,
                                   ReportRepository reportRepository, StorageService storageService,
                                   ObjectMapper objectMapper,
                                   @Value("${app.reports.max-pdf-pages}") int maxPdfPages) {
        this.agentCall = agentCall;
        this.client = client;
        this.settings = ai.agents().reportExtraction();
        this.prompts = prompts;
        this.reportRepository = reportRepository;
        this.storageService = storageService;
        this.objectMapper = objectMapper;
        this.maxPdfPages = maxPdfPages;
    }

    /** Starts extraction on a background thread and returns immediately. */
    @Async
    public void extractAsync(Long reportId) {
        extract(reportId);
    }

    /** Extracts one report. Never throws: a failure is stored on the report (and in the agent log). */
    public void extract(Long reportId) {
        Report report = reportRepository.findById(reportId).orElse(null);
        if (report == null || report.getExtractionStatus() != ExtractionStatus.PENDING) {
            return; // deleted, or already processed
        }
        try {
            List<Media> images = toImages(report);
            ReportExtraction extraction = agentCall.run(new AgentCall.Request(AGENT_NAME, settings, client, PROMPT,
                            prompts.load("report-extraction"),
                            USER_INSTRUCTION + "\n(File: " + report.getOriginalFilename() + ")",
                            images, null, reportId),
                    ReportExtraction.class,
                    e -> "Read as " + (e.reportType() == null ? ReportType.OTHER : e.reportType())
                            + " with overall confidence " + (e.confidence() == null ? Confidence.LOW : e.confidence()));

            report.completeExtraction(
                    extraction.reportType() == null ? ReportType.OTHER : extraction.reportType(),
                    parseDate(extraction.reportDate()),
                    extraction.toReadableText(),
                    objectMapper.writeValueAsString(extraction),
                    extraction.confidence() == null ? Confidence.LOW : extraction.confidence());
            reportRepository.save(report);
        } catch (Exception e) {
            log.warn("Extraction failed for report {}: {}", reportId, e.getMessage());
            report.failExtraction(truncate("Could not read this report: " + e.getMessage(), 1000));
            reportRepository.save(report);
        }
    }

    /** Images are sent as they are; each PDF page is rendered to a PNG image first. */
    private List<Media> toImages(Report report) throws IOException {
        byte[] bytes = storageService.readBytes(report.getStoragePath());
        if (!FileTypeDetector.PDF.mimeType().equals(report.getContentType())) {
            return List.of(new Media(MimeType.valueOf(report.getContentType()), new ByteArrayResource(bytes)));
        }
        List<Media> pages = new ArrayList<>();
        try (PDDocument pdf = Loader.loadPDF(bytes)) {
            PDFRenderer renderer = new PDFRenderer(pdf);
            int pageCount = Math.min(pdf.getNumberOfPages(), maxPdfPages);
            for (int i = 0; i < pageCount; i++) {
                BufferedImage image = renderer.renderImageWithDPI(i, 150, ImageType.RGB);
                pages.add(new Media(MimeTypeUtils.IMAGE_PNG, new ByteArrayResource(toPng(image))));
            }
        }
        if (pages.isEmpty()) {
            throw new IllegalStateException("The PDF has no pages");
        }
        return pages;
    }

    private static byte[] toPng(BufferedImage image) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static LocalDate parseDate(String isoDate) {
        if (isoDate == null || isoDate.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(isoDate.strip());
        } catch (DateTimeParseException e) {
            return null; // an unusual format; the date is still in the readable text
        }
    }

    private static String truncate(String text, int max) {
        return text == null || text.length() <= max ? text : text.substring(0, max);
    }
}
