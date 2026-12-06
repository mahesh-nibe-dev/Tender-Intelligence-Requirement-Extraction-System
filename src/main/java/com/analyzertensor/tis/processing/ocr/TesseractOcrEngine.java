package com.analyzertensor.tis.processing.ocr;

import com.analyzertensor.tis.processing.config.ProcessingProperties;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Tesseract CLI-based {@link OcrEngine} implementation that isolates native execution outside
 * the JVM heap and extracts both text and confidence scores from TSV output.
 */
@Component
public class TesseractOcrEngine implements OcrEngine {

    private static final Logger log = LoggerFactory.getLogger(TesseractOcrEngine.class);

    private final ProcessingProperties processingProperties;

    public TesseractOcrEngine(ProcessingProperties processingProperties) {
        this.processingProperties = processingProperties;
    }

    @Override
    public boolean isAvailable() {
        ProcessingProperties.Ocr ocr = processingProperties.getOcr();
        if (!ocr.isEnabled()) {
            return false;
        }
        String command = ocr.getTesseractCommand();
        if (command == null || command.isBlank()) {
            return false;
        }
        try {
            Process process = new ProcessBuilder(command, "--version")
                    .redirectErrorStream(true)
                    .start();
            boolean finished = process.waitFor(5, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return false;
            }
            return process.exitValue() == 0;
        } catch (IOException ex) {
            return false;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @Override
    public OcrRecognitionResult recognize(BufferedImage image, OcrContext context) {
        if (image == null) {
            return OcrRecognitionResult.failed("Cannot run OCR on null image.");
        }
        ProcessingProperties.Ocr ocr = processingProperties.getOcr();
        if (!ocr.isEnabled()) {
            return OcrRecognitionResult.unavailable("OCR processing is disabled by configuration.");
        }
        if (!isAvailable()) {
            return OcrRecognitionResult.unavailable(
                    "Tesseract OCR executable '" + ocr.getTesseractCommand() + "' is unavailable.");
        }

        Path tempImage = null;
        try {
            tempImage = Files.createTempFile("tis-ocr-", ".png");
            if (!ImageIO.write(image, "png", tempImage.toFile())) {
                return OcrRecognitionResult.failed("Failed to encode image for OCR.");
            }

            ProcessBuilder pb = new ProcessBuilder(
                    ocr.getTesseractCommand(),
                    tempImage.toAbsolutePath().toString(),
                    "stdout",
                    "-l",
                    ocr.getLanguage(),
                    "tsv"
            );
            Process process = pb.start();
            byte[] stdoutBytes = process.getInputStream().readAllBytes();
            byte[] stderrBytes = process.getErrorStream().readAllBytes();

            boolean finished = process.waitFor(ocr.getTimeoutSeconds(), TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return OcrRecognitionResult.failed(
                        "Tesseract OCR timed out after " + ocr.getTimeoutSeconds() + " seconds.");
            }
            if (process.exitValue() != 0) {
                String err = new String(stderrBytes, StandardCharsets.UTF_8).trim();
                log.warn("Tesseract OCR failed for document {} page {}: {}",
                        context.documentId(), context.pageNumber(), err);
                return OcrRecognitionResult.failed(
                        err.isEmpty() ? "Tesseract exited with code " + process.exitValue() : err);
            }

            String tsv = new String(stdoutBytes, StandardCharsets.UTF_8);
            return parseTsvOutput(tsv);
        } catch (IOException ex) {
            log.warn("OCR IO failure for document {} page {}: {}",
                    context.documentId(), context.pageNumber(), ex.getMessage());
            return OcrRecognitionResult.failed("OCR execution failed: " + ex.getMessage());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return OcrRecognitionResult.failed("OCR execution interrupted.");
        } finally {
            if (tempImage != null) {
                try {
                    Files.deleteIfExists(tempImage);
                } catch (IOException ignored) {
                }
            }
        }
    }

    OcrRecognitionResult parseTsvOutput(String tsv) {
        if (tsv == null || tsv.isBlank()) {
            return OcrRecognitionResult.success("", null);
        }

        Map<String, List<String>> lines = new LinkedHashMap<>();
        double confSum = 0.0;
        int confCount = 0;

        String[] rows = tsv.split("\\R");
        for (int i = 1; i < rows.length; i++) {
            String row = rows[i];
            if (row.isBlank()) {
                continue;
            }
            String[] cols = row.split("\t", -1);
            if (cols.length < 12) {
                continue;
            }
            String word = cols[11].trim();
            if (word.isEmpty()) {
                continue;
            }
            String lineKey = cols[1] + ":" + cols[2] + ":" + cols[3] + ":" + cols[4];
            lines.computeIfAbsent(lineKey, k -> new ArrayList<>()).add(word);

            try {
                double conf = Double.parseDouble(cols[10].trim());
                if (conf >= 0.0 && conf <= 100.0) {
                    confSum += conf;
                    confCount++;
                }
            } catch (NumberFormatException ignored) {
            }
        }

        StringBuilder joined = new StringBuilder();
        for (List<String> words : lines.values()) {
            if (joined.length() > 0) {
                joined.append('\n');
            }
            joined.append(String.join(" ", words));
        }

        BigDecimal avgConfidence = confCount > 0
                ? BigDecimal.valueOf(confSum / (confCount * 100.0)).setScale(4, RoundingMode.HALF_UP)
                : null;
        return OcrRecognitionResult.success(joined.toString(), avgConfidence);
    }
}
