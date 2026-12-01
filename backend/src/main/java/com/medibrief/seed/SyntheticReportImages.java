package com.medibrief.seed;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

import javax.imageio.ImageIO;

/**
 * Draws simple, clearly synthetic report images (PNG) for demo data and the
 * evaluation. No real patient data is ever used.
 */
public final class SyntheticReportImages {

    /** One row of a lab table: test, value, unit, reference range, flag ("" if normal). */
    public record LabRow(String test, String value, String unit, String range, String flag) {
    }

    private SyntheticReportImages() {
    }

    public static byte[] labReport(String labName, String patientName, String date, String title, List<LabRow> rows) {
        int height = 330 + rows.size() * 34;
        BufferedImage img = new BufferedImage(900, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = start(img);

        g.setColor(new Color(20, 70, 140));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 28));
        g.drawString(labName, 40, 55);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        g.drawString("SYNTHETIC TEST DOCUMENT - NOT A REAL REPORT", 40, 80);

        g.setColor(Color.BLACK);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 18));
        g.drawString("Patient: " + patientName, 40, 125);
        g.drawString("Date: " + date, 600, 125);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 22));
        g.drawString(title, 40, 170);

        int y = 215;
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 17));
        g.drawString("Test", 40, y);
        g.drawString("Result", 360, y);
        g.drawString("Unit", 500, y);
        g.drawString("Reference range", 640, y);
        g.drawLine(40, y + 10, 860, y + 10);

        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 17));
        for (LabRow row : rows) {
            y += 34;
            boolean abnormal = row.flag() != null && !row.flag().isBlank();
            g.setColor(Color.BLACK);
            g.drawString(row.test(), 40, y);
            g.setColor(abnormal ? new Color(180, 0, 0) : Color.BLACK);
            g.drawString(row.value() + (abnormal ? " " + row.flag() : ""), 360, y);
            g.setColor(Color.BLACK);
            g.drawString(row.unit(), 500, y);
            g.drawString(row.range(), 640, y);
        }

        g.setFont(new Font(Font.SANS_SERIF, Font.ITALIC, 14));
        g.drawString("H = High, L = Low.  -- End of report --", 40, y + 60);
        g.dispose();
        return toPng(img);
    }

    public static byte[] prescription(String doctorName, String patientName, String date, List<String> lines) {
        int height = 320 + lines.size() * 42;
        BufferedImage img = new BufferedImage(800, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = start(img);

        g.setColor(new Color(0, 100, 80));
        g.setFont(new Font(Font.SERIF, Font.BOLD, 26));
        g.drawString(doctorName, 40, 55);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        g.drawString("SYNTHETIC TEST DOCUMENT - NOT A REAL PRESCRIPTION", 40, 80);
        g.setStroke(new BasicStroke(2));
        g.drawLine(40, 95, 760, 95);

        g.setColor(Color.BLACK);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 18));
        g.drawString("Patient: " + patientName, 40, 135);
        g.drawString("Date: " + date, 540, 135);

        g.setFont(new Font(Font.SERIF, Font.BOLD, 36));
        g.drawString("Rx", 40, 195);

        // A slanted, italic font gives a rough "handwritten" feel.
        g.setFont(new Font(Font.SERIF, Font.ITALIC, 22));
        int y = 245;
        for (String line : lines) {
            g.drawString(line, 70, y);
            y += 42;
        }
        g.dispose();
        return toPng(img);
    }

    private static Graphics2D start(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        return g;
    }

    private static byte[] toPng(BufferedImage img) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(img, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
