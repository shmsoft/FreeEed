/*
 *
 * Copyright SHMsoft, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.freeeed.engine;

import com.google.common.io.Files;
import org.freeeed.ai.ExtractPiiAws;
import org.freeeed.ai.ExtractPiiInabia;
import org.freeeed.ai.SummarizeText;
import org.freeeed.api.tika.TikaRestApi;
import org.freeeed.html.DocumentToHtml;
import org.freeeed.main.DocumentMetadata;
import org.freeeed.main.DocumentMetadataKeys;
import org.freeeed.print.OfficePrint;
import org.freeeed.services.Util;
import org.freeeed.util.LogFactory;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.Map;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * The per-document step: takes one item and returns what was found in it.
 *
 * Everything it needs comes in through the constructor and the two arguments of
 * {@link #process}. It reads no project and no settings, gives out no document id, and writes
 * nothing to the output, the index or the progress display: all of that is done with the
 * result, by a {@link ResultHandler}.
 */
public final class DocumentProcessor {

    private static final Logger LOGGER = LogFactory.getLogger(DocumentProcessor.class.getName());

    private final ProcessingOptions options;
    private final EnrichmentBudget enrichmentBudget;

    public DocumentProcessor(ProcessingOptions options, EnrichmentBudget enrichmentBudget) {
        this.options = options;
        this.enrichmentBudget = enrichmentBudget;
    }

    /**
     * Extracts text and metadata, hashes the document, and makes its PDF image and HTML preview
     * if the options ask for them.
     *
     * @param item the document
     * @param workDir an empty directory for this call alone. The preview the result points to
     * is made in it. The image is not: see {@link #createImage}.
     * @return the result; never null. A failure is reported in the result, not thrown.
     */
    public ProcessingResult process(ProcessingItem item, File workDir) {
        LOGGER.finer("Processing file: " + item.getOriginalName());
        // Document metadata, derived from Tika metadata class
        DocumentMetadata metadata = new DocumentMetadata();
        ProcessingResult.Builder result = ProcessingResult.builder(item, metadata);
        String exceptionMessage = null;
        try {
            metadata.setOriginalPath(item.getOriginalPath());
            metadata.setFullPath(item.getFullPath());
            metadata.setHasAttachments(item.hasAttachments());
            metadata.setHasParent(item.hasParent());
            // extract file contents with Tika
            // Tika metadata class contains references to metadata and file text
            extractMetadata(item, metadata);
            if (options.isRemoveSystemFiles() && Util.isSystemFile(metadata)) {
                LOGGER.finer("File is recognized as system file and is not processed further: " +
                        item.getFile().getPath());
                return result.leftOut().build();
            }
            metadata.setCustodian(item.getCustodian());
            // add Hash to metadata
            String hash = Util.createKeyHash(item.getFile(), metadata);
            metadata.setHash(hash.toString());
            result.hashed();
            enrichMetadata(metadata);
        } catch (Exception e) {
            // Catch Exception (not just IOException): a runtime failure on one file must be
            // recorded as a processing exception on THAT file and not propagate up to abort
            // the rest of the collection.
            LOGGER.warning("Exception processing file: " + e.getMessage());
            exceptionMessage = (e.getMessage() != null) ? e.getMessage() : e.toString();
        }
        if (exceptionMessage != null) {
            return result.error(exceptionMessage).build();
        }
        File imageFile = null;
        if (options.isCreatePdf()) {
            imageFile = createImage(item);
        }
        if (options.isPreview()) {
            try {
                result.previewFile(createPreview(item, workDir));
            } catch (Exception e) {
                result.previewFailed(e.getMessage());
            }
        }
        if (imageFile != null && imageFile.exists()) {
            result.imageFile(imageFile);
        }
        return result.build();
    }

    /**
     * Extracts document metadata. Text is part of it. Forensics information is
     * part of it.
     */
    private void extractMetadata(ProcessingItem item, DocumentMetadata metadata) {
        TikaRestApi tikaRestApi = new TikaRestApi();
        try {
            String fileContent = tikaRestApi.getText(item.getFile(), options.isOcrEnabled());
            metadata.set(DocumentMetadataKeys.DOCUMENT_TEXT, fileContent);
            // Extract metadata
            Map<String, String> metadataMap = tikaRestApi.getMetadata(item.getFile());
            for (Map.Entry<String, String> entry : metadataMap.entrySet()) {
                metadata.set(entry.getKey(), entry.getValue());
            }
        } catch (Exception e) {
            LOGGER.severe("Failed to extract metadata from " + item.getFile());
        }
    }

    /**
     * Makes the PDF image of the document.
     *
     * The image is not made in the work directory. The imaging code writes it, and the files it
     * makes on the way, next to the file it is given, and whether it succeeds depends on the
     * path of that file. Imaging a copy in the work directory would therefore give some
     * documents an image they do not get today. Until that is decided, the image stays where it
     * always was: next to the file of the item.
     *
     * @return where the image is if one was made; it may not exist
     */
    private File createImage(ProcessingItem item) {
        OfficePrint.getInstance().createPdf(item.getFile(), item.getOriginalName());
        return new File(item.getFile().getPath() + ".pdf");
    }

    private File createPreview(ProcessingItem item, File workDir) throws Exception {
        //convert using open office (special processing for eml files)
        String outputHtmlFileName = workDir.getPath() + File.separator + item.getFile().getName() + ".html";
        File outputHtmlFile = new File(outputHtmlFileName);
        DocumentToHtml.getInstance().createHtml(item.getFile(), outputHtmlFile, item.getOriginalName());
        //link the image files to be downloaded by the UI file download controller
        prepareImageSrcForUI(outputHtmlFile, item.getFile().getName());
        return outputHtmlFile;
    }

    private void prepareImageSrcForUI(File htmlFile, String docName) throws IOException {
        String htmlContent = Files.toString(htmlFile, Charset.defaultCharset());
        String replaceWhat = "SRC=\"" + Pattern.quote(docName) + "_html_";
        String replacement = "SRC=\"filedownload.html?action=exportHtmlImage&docPath=" + docName + "_html_";
        htmlContent = htmlContent.replaceAll(replaceWhat, replacement);

        Files.write(htmlContent, htmlFile, Charset.defaultCharset());
    }

    private void enrichMetadata(DocumentMetadata metadata) {
        addPii(metadata);
        addSummary(metadata);
    }

    private void addPii(DocumentMetadata metadata) {
        // Extract PII if required
        String documentText = metadata.getDocumentText();
        if (options.isPiiActive() && enrichmentBudget.piiAllowed(options.getPiiLimit())) {
            String extractedPii = "";
            if (options.isPiiInabia()) {
                String piiToken = options.getPiiToken();
                ExtractPiiInabia extractor = new ExtractPiiInabia(piiToken);
                extractedPii = extractor.extractPiiAsString(documentText);
            } else {
                String key = options.getAwsAccessKeyId();
                String secretKey = options.getAwsSecretAccessKey();
                extractedPii = new ExtractPiiAws(key, secretKey).extractPIIBySegment(documentText).toString();
            }
            boolean found = !extractedPii.isEmpty();
            if (found) {
                metadata.addField(DocumentMetadataKeys.EXTRACTED_PII, extractedPii);
            }
            enrichmentBudget.piiProcessed(found);
        }
    }

    private void addSummary(DocumentMetadata metadata) {
        // Add summary if required
        String documentText = metadata.getDocumentText();
        if (options.isSummarizeActive() && enrichmentBudget.summaryAllowed(options.getSummarizeLimit())) {
            String summary = "";
            SummarizeText summarizer = new SummarizeText();
            summary = summarizer.summarizeText(documentText, options.getSummarizeModel());
            if (!summary.isEmpty()) {
                metadata.addField(DocumentMetadataKeys.SUMMARY, summary);
            }
            enrichmentBudget.summaryProcessed();
        }
    }
}
