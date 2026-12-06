package com.analyzertensor.tis.processing.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for PDF, Excel, Image, and OCR document processing.
 */
@ConfigurationProperties(prefix = "tis.processing")
public class ProcessingProperties {

    private Pdf pdf = new Pdf();
    private Ocr ocr = new Ocr();

    public Pdf getPdf() {
        return pdf;
    }

    public void setPdf(Pdf pdf) {
        this.pdf = pdf;
    }

    public Ocr getOcr() {
        return ocr;
    }

    public void setOcr(Ocr ocr) {
        this.ocr = ocr;
    }

    public static class Pdf {
        private int minDigitalCharsPerPage = 30;
        private int ocrDpi = 250;

        public int getMinDigitalCharsPerPage() {
            return minDigitalCharsPerPage;
        }

        public void setMinDigitalCharsPerPage(int minDigitalCharsPerPage) {
            this.minDigitalCharsPerPage = minDigitalCharsPerPage;
        }

        public int getOcrDpi() {
            return ocrDpi;
        }

        public void setOcrDpi(int ocrDpi) {
            this.ocrDpi = ocrDpi;
        }
    }

    public static class Ocr {
        private boolean enabled = true;
        private String tesseractCommand = "tesseract";
        private String language = "eng";
        private int timeoutSeconds = 30;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getTesseractCommand() {
            return tesseractCommand;
        }

        public void setTesseractCommand(String tesseractCommand) {
            this.tesseractCommand = tesseractCommand;
        }

        public String getLanguage() {
            return language;
        }

        public void setLanguage(String language) {
            this.language = language;
        }

        public int getTimeoutSeconds() {
            return timeoutSeconds;
        }

        public void setTimeoutSeconds(int timeoutSeconds) {
            this.timeoutSeconds = timeoutSeconds;
        }
    }
}
