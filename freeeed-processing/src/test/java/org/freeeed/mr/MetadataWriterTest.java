package org.freeeed.mr;

import org.freeeed.engine.ProcessingItem;
import org.freeeed.main.DocumentMetadata;
import org.freeeed.main.DocumentMetadataKeys;
import org.freeeed.main.ParameterProcessing;
import org.freeeed.main.ZipFileWriter;
import org.freeeed.metadata.ColumnMetadata;
import org.freeeed.services.Project;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;

public class MetadataWriterTest {

    private TestMetadataWriter metadataWriter;
    private MockZipFileWriter mockZipFileWriter;

    @Before
    public void setUp() {
        metadataWriter = new TestMetadataWriter();
        mockZipFileWriter = new MockZipFileWriter();
        metadataWriter.zipFileWriter = mockZipFileWriter;
        metadataWriter.columnMetadata = new ColumnMetadata();
        metadataWriter.columnMetadata.setFieldSeparator("|");
        metadataWriter.columnMetadata.setAllMetadata("standard");

        Project.getCurrentProject().setMetadataCollect("standard");
        Project.getCurrentProject().setFieldSeparator("|");
        Project.getCurrentProject().setCurrentCustodian("custodian");
    }

    @Test
    public void testWriteWithPdf() throws IOException, InterruptedException {
        DocumentMetadata metadata = new DocumentMetadata();
        metadata.set(DocumentMetadataKeys.DOCUMENT_ORIGINAL_PATH, "/data/test.txt");
        metadata.set(DocumentMetadataKeys.DOCUMENT_TEXT, "test text");

        File tempFile = File.createTempFile("test", ".txt");
        tempFile.deleteOnExit();
        File imageFile = File.createTempFile("test", ".pdf");
        imageFile.deleteOnExit();
        Files.write(imageFile.toPath(), new byte[] { (byte) 0xFB, (byte) 0xF0 });
        ProcessingItem item = ProcessingItem.builder(1, tempFile, "test.txt").build();

        metadataWriter.write(item, metadata, imageFile);

        // Verify PDF was added to zip
        assertTrue("PDF file should be added to images folder",
                mockZipFileWriter.lastEntryName != null &&
                        mockZipFileWriter.lastEntryName.startsWith("images/") &&
                        mockZipFileWriter.lastEntryName.endsWith(".pdf"));
        assertArrayEquals(new byte[] { (byte) 0xFB, (byte) 0xF0 }, mockZipFileWriter.lastContent);
    }

    @Test
    public void testWriteWithoutPdf() throws IOException, InterruptedException {
        DocumentMetadata metadata = new DocumentMetadata();
        metadata.set(DocumentMetadataKeys.DOCUMENT_ORIGINAL_PATH, "/data/test.txt");
        metadata.set(DocumentMetadataKeys.DOCUMENT_TEXT, "test text");

        File tempFile = File.createTempFile("test", ".txt");
        tempFile.deleteOnExit();
        ProcessingItem item = ProcessingItem.builder(1, tempFile, "test.txt").build();

        metadataWriter.write(item, metadata, null);

        // Should not crash and should not add PDF: the last entry is the native file
        assertTrue(mockZipFileWriter.lastEntryName.startsWith("native/"));
    }

    static class MockZipFileWriter extends ZipFileWriter {
        public String lastEntryName;
        public byte[] lastContent;

        @Override
        public void addBinaryFile(String entryName, byte[] fileContent, int length) throws IOException {
            this.lastEntryName = entryName;
            this.lastContent = fileContent;
        }

        @Override
        public void addTextFile(String entryName, String textContent) throws IOException {
            // ignore
        }
    }

    static class TestMetadataWriter extends MetadataWriter {
        // Override to avoid file I/O and NPE
        @Override
        protected void appendMetadata(String string) throws IOException {
            // Do nothing
        }
    }
}
