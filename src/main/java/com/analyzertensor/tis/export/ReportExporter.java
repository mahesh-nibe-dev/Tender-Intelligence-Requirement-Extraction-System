package com.analyzertensor.tis.export;

import com.analyzertensor.tis.reporting.TenderReport;
import java.io.OutputStream;

/**
 * Strategy interface for rendering a consolidated {@link TenderReport} into a concrete export format.
 */
public interface ReportExporter {

    ExportFormat format();

    void writeExport(TenderReport report, OutputStream outputStream);
}
