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
import com.medibrief.ai.AgentStepException;
import com.medibrief.ai.AiFailure;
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
 * Reads reports and prescriptions with the configured vision provider, with Groq as a fallback.
 *
 * Images are sent as base64 data URLs in the OpenAI-compatible message format; each PDF
 * page is first rendered to a PNG with Apache PDFBox (at most the first 5 pages).
 * Runs in the background (@Async) so the patient's upload returns immediately.
 */
@Service
public class ReportExtractionService {

    public static final String AGENT_NAME = "ReportExtractor";
    private static final String PROMPT = "report-extraction.md";
    private static final int GROQ_MAX_IMAGES = 3;
    // Leave room for the prompts and JSON around the base64 images in Groq's 20 MB request.
    private static final int GROQ_IMAGE_PAYLOAD_BUDGET = 19_900_000;
    private static final int DEEPSEEK_MAX_IMAGES = 600;
    // Reserve space for message text and JSON framing within the provider's 48 MiB request limit.
    private static final int DEEPSEEK_IMAGE_PAYLOAD_BUDGET = 47 * 1024 * 1024;
    private static final Logger log = LoggerFactory.getLogger(ReportExtractionService.class);
    private static final String USER_INSTRUCTION =
            "Extract the information from this medical document. If there are several images, "
                    + "they are consecutive pages of the same document.";

    private final AgentCall agentCall;
    private final ChatClient client;
    private final AiProperties.Agent settings;
    private final ChatClient fallbackClient;
    private final AiProperties.Agent fallbackSettings;
    private final boolean fallbackEnabled;
    private final PromptLoader prompts;
    private final ReportRepository reportRepository;
    private final StorageService storageService;
    private final ObjectMapper objectMapper;
    private final int maxPdfPages;

    public ReportExtractionService(AgentCall agentCall,
                                   @Qualifier("reportExtractionChatClient") ChatClient client,
                                   @Qualifier("reportExtractionFallbackChatClient") ChatClient fallbackClient,
                                   AiProperties ai, PromptLoader prompts,
                                   ReportRepository reportRepository, StorageService storageService,
                                   ObjectMapper objectMapper,
                                   @Value("${app.reports.vision-fallback-enabled}") boolean fallbackEnabled,
                                   @Value("${app.reports.max-pdf-pages}") int maxPdfPages) {
        this.agentCall = agentCall;
        this.client = client;
        this.settings = ai.agents().reportExtraction();
        this.fallbackClient = fallbackClient;
        this.fallbackSettings = ai.agents().reportExtractionFallback();
        this.fallbackEnabled = fallbackEnabled
                && !(settings.provider().equals(fallbackSettings.provider())
                        && settings.model().equals(fallbackSettings.model()));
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
            ReportExtraction extraction = readReport(report, toImages(report));

            report.completeExtraction(
                    extraction.reportType() == null ? ReportType.OTHER : extraction.reportType(),
                    parseDate(extraction.reportDate()),
                    extraction.toReadableText(),
                    objectMapper.writeValueAsString(extraction),
                    extraction.confidence() == null ? Confidence.LOW : extraction.confidence());
            reportRepository.save(report);
        } catch (Exception e) {
            String reason = AiFailure.describe(e);
            log.warn("Report #{} | extraction failed | {}", reportId, reason, e);
            report.failExtraction(truncate("Could not read this report: " + e.getMessage(), 1000));
            reportRepository.save(report);
        }
    }

    private ReportExtraction readReport(Report report, List<Media> images) {
        String systemPrompt = prompts.load("report-extraction");
        String instruction = USER_INSTRUCTION + "\n(File: " + report.getOriginalFilename() + ")";
        try {
            return readWithProvider(report.getId(), settings, client, systemPrompt, instruction, images);
        } catch (AgentStepException primaryFailure) {
            if (!fallbackEnabled) {
                throw primaryFailure;
            }
            log.warn("Report #{} | {} | trying {} / {}", report.getId(), AiFailure.describe(primaryFailure),
                    fallbackSettings.provider(), fallbackSettings.model());
            try {
                return readWithProvider(report.getId(), fallbackSettings, fallbackClient, systemPrompt, instruction, images);
            } catch (AgentStepException fallbackFailure) {
                fallbackFailure.addSuppressed(primaryFailure);
                throw fallbackFailure;
            }
        }
    }

    private ReportExtraction readWithProvider(Long reportId, AiProperties.Agent agent, ChatClient chat,
                                               String systemPrompt, String instruction, List<Media> images) {
        boolean deepseek = "deepseek".equals(agent.provider());
        return readBatches(reportId, agent, chat, systemPrompt, instruction, images,
                deepseek ? DEEPSEEK_MAX_IMAGES : GROQ_MAX_IMAGES,
                deepseek ? DEEPSEEK_IMAGE_PAYLOAD_BUDGET : GROQ_IMAGE_PAYLOAD_BUDGET);
    }

    private ReportExtraction readBatches(Long reportId, AiProperties.Agent agent, ChatClient chat, String systemPrompt,
                                         String instruction, List<Media> images, int maxImages, int payloadBudget) {
        List<ReportExtraction> parts = new ArrayList<>();
        List<List<Media>> batches = imageBatches(images, maxImages, payloadBudget, agent.provider());
        int firstPage = 1;
        for (List<Media> batch : batches) {
            int lastPage = firstPage + batch.size() - 1;
            String batchInstruction = instruction + "\nRead only the supplied pages ("
                    + firstPage + " to " + lastPage + " of " + images.size() + ").";
            parts.add(readImages(reportId, agent, chat, systemPrompt, batchInstruction, batch));
            firstPage = lastPage + 1;
        }
        return parts.size() == 1 ? parts.getFirst() : ReportExtraction.combine(parts);
    }

    private ReportExtraction readImages(Long reportId, AiProperties.Agent agent, ChatClient chat,
                                        String systemPrompt, String instruction, List<Media> images) {
        return agentCall.run(new AgentCall.Request(AGENT_NAME, agent, chat, PROMPT,
                        systemPrompt, instruction, images, null, reportId),
                ReportExtraction.class,
                e -> "Read as " + (e.reportType() == null ? ReportType.OTHER : e.reportType())
                        + " with overall confidence " + (e.confidence() == null ? Confidence.LOW : e.confidence()));
    }

    private static List<List<Media>> imageBatches(List<Media> images, int maxImages, int payloadBudget, String provider) {
        List<List<Media>> batches = new ArrayList<>();
        List<Media> batch = new ArrayList<>();
        int batchBytes = 0;
        for (Media image : images) {
            int encodedBytes = ((image.getDataAsByteArray().length + 2) / 3) * 4;
            if (encodedBytes > payloadBudget) {
                throw new AgentStepException("An image exceeds the " + provider + " report reader's request size limit.", null);
            }
            if (batch.size() == maxImages || batchBytes + encodedBytes > payloadBudget) {
                batches.add(batch);
                batch = new ArrayList<>();
                batchBytes = 0;
            }
            batch.add(image);
            batchBytes += encodedBytes;
        }
        batches.add(batch);
        return batches;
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
