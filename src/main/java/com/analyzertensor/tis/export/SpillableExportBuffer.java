package com.analyzertensor.tis.export;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import org.springframework.core.io.AbstractResource;
import org.springframework.core.io.Resource;

/**
 * Threshold-backed buffer that holds typical report exports in memory and spills large payloads
 * to a temporary file so heap usage remains bounded, cleaning up temporary storage on stream close.
 */
final class SpillableExportBuffer implements AutoCloseable {

    private static final int IN_MEMORY_THRESHOLD_BYTES = 512 * 1024;

    private final String tempFilePrefix;
    private final String tempFileSuffix;
    private final BufferOutputStream outputStream = new BufferOutputStream();
    private boolean closed = false;
    private boolean convertedToResource = false;

    SpillableExportBuffer(ExportFormat format) {
        this.tempFilePrefix = "tis-report-export-";
        this.tempFileSuffix = format.extension();
    }

    OutputStream outputStream() {
        return outputStream;
    }

    long size() {
        return outputStream.size;
    }

    Resource toResource() throws IOException {
        outputStream.close();
        convertedToResource = true;
        if (outputStream.tempFile != null) {
            Path file = outputStream.tempFile;
            long len = Files.size(file);
            return new TempFileCleaningResource(file, len);
        }
        byte[] bytes = outputStream.memoryBuffer.toByteArray();
        return new InMemoryExportResource(bytes);
    }

    @Override
    public void close() throws IOException {
        if (!closed) {
            closed = true;
            outputStream.close();
            if (!convertedToResource && outputStream.tempFile != null) {
                Files.deleteIfExists(outputStream.tempFile);
            }
        }
    }

    private final class BufferOutputStream extends OutputStream {
        private ByteArrayOutputStream memoryBuffer = new ByteArrayOutputStream(16 * 1024);
        private OutputStream fileStream;
        private Path tempFile;
        private long size = 0;

        @Override
        public void write(int b) throws IOException {
            ensureCapacity(1);
            if (fileStream != null) {
                fileStream.write(b);
            } else {
                memoryBuffer.write(b);
            }
            size++;
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            Objects.checkFromIndexSize(off, len, b.length);
            if (len == 0) {
                return;
            }
            ensureCapacity(len);
            if (fileStream != null) {
                fileStream.write(b, off, len);
            } else {
                memoryBuffer.write(b, off, len);
            }
            size += len;
        }

        @Override
        public void flush() throws IOException {
            if (fileStream != null) {
                fileStream.flush();
            }
        }

        @Override
        public void close() throws IOException {
            if (fileStream != null) {
                fileStream.close();
                fileStream = null;
            }
        }

        private void ensureCapacity(int incomingBytes) throws IOException {
            if (fileStream == null && size + incomingBytes > IN_MEMORY_THRESHOLD_BYTES) {
                tempFile = Files.createTempFile(tempFilePrefix, tempFileSuffix);
                fileStream = Files.newOutputStream(tempFile);
                memoryBuffer.writeTo(fileStream);
                memoryBuffer = null;
            }
        }
    }

    private static final class InMemoryExportResource extends AbstractResource {
        private final byte[] bytes;

        private InMemoryExportResource(byte[] bytes) {
            this.bytes = bytes;
        }

        @Override
        public String getDescription() {
            return "In-memory tender report export resource (" + bytes.length + " bytes)";
        }

        @Override
        public long contentLength() {
            return bytes.length;
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(bytes);
        }
    }

    private static final class TempFileCleaningResource extends AbstractResource {
        private final Path file;
        private final long length;

        private TempFileCleaningResource(Path file, long length) {
            this.file = file;
            this.length = length;
        }

        @Override
        public String getDescription() {
            return "Temporary file tender report export resource (" + length + " bytes)";
        }

        @Override
        public long contentLength() {
            return length;
        }

        @Override
        public InputStream getInputStream() throws IOException {
            InputStream delegate = Files.newInputStream(file);
            return new FilterInputStream(delegate) {
                @Override
                public void close() throws IOException {
                    try {
                        super.close();
                    } finally {
                        Files.deleteIfExists(file);
                    }
                }
            };
        }
    }
}
