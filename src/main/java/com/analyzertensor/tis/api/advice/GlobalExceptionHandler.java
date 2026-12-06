package com.analyzertensor.tis.api.advice;

import com.analyzertensor.tis.common.exception.DocumentNotFoundException;
import com.analyzertensor.tis.common.exception.IngestionValidationException;
import com.analyzertensor.tis.common.exception.ReportExportException;
import com.analyzertensor.tis.common.exception.TenderNotFoundException;
import com.analyzertensor.tis.common.exception.UnsupportedExportFormatException;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

/**
 * Centralized REST exception mapping ensuring safe error payloads without internal stack or path leaks.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(TenderNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleTenderNotFound(
            TenderNotFoundException ex,
            HttpServletRequest request) {
        return build(HttpStatus.NOT_FOUND, "TENDER_NOT_FOUND", ex.getMessage(), request, List.of());
    }

    @ExceptionHandler(DocumentNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleDocumentNotFound(
            DocumentNotFoundException ex,
            HttpServletRequest request) {
        return build(HttpStatus.NOT_FOUND, "DOCUMENT_NOT_FOUND", ex.getMessage(), request, List.of());
    }

    @ExceptionHandler(IngestionValidationException.class)
    public ResponseEntity<ApiErrorResponse> handleIngestionValidation(
            IngestionValidationException ex,
            HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, "INGESTION_VALIDATION_ERROR", ex.getMessage(), request, List.of());
    }

    @ExceptionHandler(UnsupportedExportFormatException.class)
    public ResponseEntity<ApiErrorResponse> handleUnsupportedExportFormat(
            UnsupportedExportFormatException ex,
            HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, "UNSUPPORTED_EXPORT_FORMAT", ex.getMessage(), request, List.of());
    }

    @ExceptionHandler(ReportExportException.class)
    public ResponseEntity<ApiErrorResponse> handleReportExportFailure(
            ReportExportException ex,
            HttpServletRequest request) {
        log.error("Report export failed on path {}: {}", request.getRequestURI(), ex.getMessage(), ex);
        return build(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "REPORT_EXPORT_FAILED",
                "Unable to generate the requested report export.",
                request,
                List.of()
        );
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ApiErrorResponse> handleMissingMultipartPart(
            MissingServletRequestPartException ex,
            HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, "MISSING_FILE_PART", ex.getMessage(), request, List.of());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handleTypeMismatch(
            MethodArgumentTypeMismatchException ex,
            HttpServletRequest request) {
        String message = "Invalid parameter '" + ex.getName() + "'";
        return build(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", message, request, List.of());
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiErrorResponse> handleMissingParam(
            MissingServletRequestParameterException ex,
            HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, "MISSING_PARAMETER", ex.getMessage(), request, List.of());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleUnreadableBody(
            HttpMessageNotReadableException ex,
            HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, "INVALID_REQUEST_BODY", "Malformed JSON request payload.", request, List.of());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleBeanValidation(
            MethodArgumentNotValidException ex,
            HttpServletRequest request) {
        List<String> details = ex.getBindingResult().getFieldErrors().stream()
                .map(err -> err.getField() + ": " + err.getDefaultMessage())
                .toList();
        return build(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Request validation failed.", request, details);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiErrorResponse> handleMaxUploadSizeExceeded(
            MaxUploadSizeExceededException ex,
            HttpServletRequest request) {
        return build(
                HttpStatus.PAYLOAD_TOO_LARGE,
                "PAYLOAD_TOO_LARGE",
                "Uploaded payload exceeds the maximum permitted request or file size.",
                request,
                List.of()
        );
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(
            Exception ex,
            HttpServletRequest request) {
        log.error("Unhandled exception on path {}: {}", request.getRequestURI(), ex.getMessage(), ex);
        return build(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "INTERNAL_SERVER_ERROR",
                "An unexpected error occurred while processing the request.",
                request,
                List.of()
        );
    }

    private ResponseEntity<ApiErrorResponse> build(
            HttpStatus status,
            String code,
            String message,
            HttpServletRequest request,
            List<String> details) {
        ApiErrorResponse payload = new ApiErrorResponse(
                Instant.now(),
                status.value(),
                status.getReasonPhrase(),
                code,
                message,
                request.getRequestURI(),
                details
        );
        return ResponseEntity.status(status).body(payload);
    }
}
