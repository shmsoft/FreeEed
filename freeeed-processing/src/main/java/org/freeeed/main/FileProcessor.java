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
package org.freeeed.main;

import com.google.common.io.Files;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.TextField;
import org.apache.tika.metadata.Metadata;
import org.freeeed.ai.ExtractPiiAws;
import org.freeeed.ai.ExtractPiiInabia;
import org.freeeed.ai.SummarizeText;
import org.freeeed.api.tika.TikaRestApi;
import org.freeeed.data.index.LuceneIndex;
import org.freeeed.engine.ProcessingItem;
import org.freeeed.engine.ProcessingOptions;
import org.freeeed.engine.ProcessingRun;
import org.freeeed.data.index.SolrIndex;
import org.freeeed.html.DocumentToHtml;
import org.freeeed.mr.MetadataWriter;
import org.freeeed.print.OfficePrint;
import org.freeeed.services.Project;
import org.freeeed.services.Settings;
import org.freeeed.services.Stats;
import org.freeeed.services.Util;
import org.freeeed.util.LogFactory;
import org.freeeed.services.Project;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.*;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * Opens the file, creates Lucene index and searches, then updates map
 */
public abstract class FileProcessor {

    private final static Logger LOGGER = LogFactory.getLogger(FileProcessor.class.getName());
    protected final ProcessingRun run;
    private final ProcessingOptions options;
    protected String zipFileName;
    protected String singleFileName;
    protected MetadataWriter metadataWriter;
    //protected int docCount;
    private String hash;

    /**
     * @param run the processing run this processor is part of
     */
    public FileProcessor(ProcessingRun run) {
        this.run = run;
        this.options = run.getOptions();
        this.metadataWriter = run.getMetadataWriter();
    }

    /**
     * The constructor as it was before a run was passed in. Kept, with
     * {@link #processFileEntry(DiscoveryFile)} and the two path methods below it, only so that
     * an older subclass, which this change leaves as it is, still compiles. Nothing else uses
     * them.
     */
    public FileProcessor(MetadataWriter metadataWriter, LuceneIndex luceneIndex) {
        this(new ProcessingRun(ProcessingOptions.ofCurrentProject(), metadataWriter));
    }

    protected void processFileEntry(DiscoveryFile discoveryFile) throws IOException, InterruptedException {
        processFileEntry(ProcessingItem.builder(run.nextItemId(), discoveryFile.getPath(), discoveryFile.getRealFileName())
                .originalPath(getOriginalDocumentPath(discoveryFile))
                .fullPath(getDocumentFullPath(discoveryFile))
                .custodian(Project.getCurrentProject().getCurrentCustodian())
                .hasAttachments(discoveryFile.isHasAttachments())
                .build());
    }

    String getOriginalDocumentPath(DiscoveryFile discoveryFile) {
        return discoveryFile.getRealFileName();
    }

    String getDocumentFullPath(DiscoveryFile discoveryFile) {
        return discoveryFile.getPath().getAbsolutePath();
    }

    /**
     * Create Apache Lucene document
     *
     * @return Lucene document
     */
    private static Document createDocument(Metadata metadata) {
        // add some Document objects containing quotes
        String title = metadata.get(ParameterProcessing.TITLE);
        // TODO - where is my title?
        if (title == null) {
            title = "";
        }

        String content = metadata.get(DocumentMetadataKeys.DOCUMENT_TEXT);

        Document doc = new Document();
        doc.add(new TextField(ParameterProcessing.TITLE, title.toLowerCase(), Field.Store.YES));
        if (content != null) {
            doc.add(new TextField(ParameterProcessing.CONTENT, content.toLowerCase(), Field.Store.NO));
        }

        //add all metadata fields
        String[] metadataNames = metadata.names();
        for (String name : metadataNames) {
            String data = metadata.get(name);
            doc.add(new TextField(name, data.toLowerCase(), Field.Store.YES));
        }

        return doc;
    }

    /**
     * Add OR statements to search input
     *
     * @param queryString
     * @return
     */
    private static String parseQueryString(String queryString) {
        StringBuilder query = new StringBuilder();
        String[] strings = queryString.split("\n");
        for (int i = 0; i < strings.length; ++i) {
            String string = strings[i];
            query.append(string);
            if (i < strings.length - 1) {
                query.append(" OR ");
            }
        }
        return query.toString();
    }

    public String getZipFileName() {
        return zipFileName;
    }

    /**
     * Zip files are the initial file format passed to Hadoop map step
     *
     * @param zipFileName
     */
    public void setZipFileName(String zipFileName) {
        this.zipFileName = zipFileName;
    }

    public String getSingleFileName() {
        return singleFileName;
    }

    // TODO method not used in project
    public void setSingleFileName(String singleFileName) {
        this.singleFileName = singleFileName;
    }

    /**
     * @param hasAttachments
     * @param hash
     * @throws IOException
     * @throws InterruptedException
     */
    abstract public void process(boolean hasAttachments, String hash) throws IOException, InterruptedException;

    /**
     * Add file to output
     *
     * @param item the document to process.
     * @throws IOException          on any IO problem.
     * @throws InterruptedException throws by Hadoop.
     */
    protected void processFileEntry(ProcessingItem item)
            throws IOException, InterruptedException {
        if (Project.getCurrentProject().isStopThePresses()) {
            return;
        }
        // update application log
        LOGGER.finer("Processing file: " + item.getOriginalName());
        String exceptionMessage = null;
        // Document metadata, derived from Tika metadata class
        DocumentMetadata metadata = new DocumentMetadata();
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
                return;
            }
            metadata.setCustodian(item.getCustodian());
            // add Hash to metadata
            hash = Util.createKeyHash(item.getFile(), metadata);
            metadata.setHash(hash.toString());
            metadata.acquireUniqueId();
            enrichMetadata(metadata);
            addToSolr(metadata);
            Stats.getInstance().increaseItemCount();

        } catch (Exception e) {
            // Catch Exception (not just IOException): a runtime failure on one file must be
            // recorded as a processing exception on THAT file and not propagate up to abort
            // the rest of the collection (see PstProcessor.collectEmails).
            LOGGER.warning("Exception processing file: " + e.getMessage());
            exceptionMessage = (e.getMessage() != null) ? e.getMessage() : e.toString();
        }
        // update exception message if error
        if (exceptionMessage != null) {
            metadata.set(DocumentMetadataKeys.PROCESSING_EXCEPTION, exceptionMessage);
        }
        if (exceptionMessage == null) {
            createImage(item);
            if (isPreview()) {
                try {
                    createHtmlForDocument(item);
                } catch (Exception e) {
                    metadata.set(DocumentMetadataKeys.PROCESSING_EXCEPTION, e.getMessage());
                }
            }
        }
        writeMetadata(item, metadata);
    }

    private boolean isPreview() {
        return options.isPreview();
    }

    private boolean isPdf() {
        return options.isCreatePdf();
    }

    private void createImage(ProcessingItem item) {
        if (isPdf()) {
            OfficePrint.getInstance().createPdf(item.getFile(), item.getOriginalName());
        }
    }

    private void createHtmlForDocument(ProcessingItem item) throws Exception {
        //first make sure the output directory is empty
        File outputDir = new File(getHtmlOutputDir());
        if (outputDir.exists()) {
            Util.deleteDirectory(outputDir);
        }

        outputDir.mkdirs();

        //convert using open office (special processing for eml files)
        String outputHtmlFileName = outputDir.getPath() + File.separator + item.getFile().getName() + ".html";
        DocumentToHtml.getInstance().createHtml(item.getFile(), new File(outputHtmlFileName), item.getOriginalName());
        //link the image files to be downloaded by the UI file download controller
        prepareImageSrcForUI(outputHtmlFileName, item.getFile().getName());
        File outputHtmlFile = new File(outputHtmlFileName);
        File htmlFile = new File(Project.getCurrentProject().getHTMLOutputDir() + File.separator + item.getOriginalName() + ".html");
        Files.createParentDirs(htmlFile);
        Files.copy(outputHtmlFile, htmlFile);
    }

    private void prepareImageSrcForUI(String htmlFileName, String docName) throws IOException {
        File htmlFile = new File(htmlFileName);
        String htmlContent = Files.toString(htmlFile, Charset.defaultCharset());
        String replaceWhat = "SRC=\"" + Pattern.quote(docName) + "_html_";
        String replacement = "SRC=\"filedownload.html?action=exportHtmlImage&docPath=" + docName + "_html_";
        htmlContent = htmlContent.replaceAll(replaceWhat, replacement);

        Files.write(htmlContent, htmlFile, Charset.defaultCharset());
    }

    private String getHtmlOutputDir() {
        return Settings.getSettings().getHTMLDir();
    }

    private String getMboxOutputDir() {
        return Settings.getSettings().getMBOXDir();
    }

    /**
     * Add the search result (Tika metadata) to Hadoop context as a map Key is
     * the MD5 of the file used to create map.
     *
     * @param metadata Metadata extracted from search.
     * @throws IOException          thrown on any IO problem.
     * @throws InterruptedException thrown by Hadoop processing.
     */
    @SuppressWarnings("all")
    private void writeMetadata(ProcessingItem item, DocumentMetadata metadata)
            throws IOException, InterruptedException {
        Map<String, String> mapWritable = createMapWritable(metadata, item);
        metadataWriter.processMap(mapWritable, item);
    }

    /**
     * Create a map
     *
     * @param metadata Hadoop metadata to insert into map
     * @param item the document currently in process
     * @return Created map
     * @throws IOException
     */
    private Map<String, String> createMapWritable(Metadata metadata, ProcessingItem item) throws IOException {
        String fileName = item.getFile().getPath();
        Map<String, String> mapWritable = new HashMap<>();
        String[] names = metadata.names();
        for (String name : names) {
            mapWritable.put(name, metadata.get(name));
        }
        //byte[] bytes = Util.getFileContent(fileName);
        //mapWritable.put(ParameterProcessing.NATIVE, Base64.getUrlEncoder().encodeToString(bytes));

        if (isPdf()) {
            String pdfFileName = fileName + ".pdf";
            if (new File(pdfFileName).exists()) {
                byte[] pdfBytes = Util.getFileContent(pdfFileName);
                mapWritable.put(ParameterProcessing.NATIVE_AS_PDF, Base64.getUrlEncoder().encodeToString(pdfBytes));
            }
        }

        createMapWritableForHtml(mapWritable);

        return mapWritable;
    }

    /**
     * Collect the html code
     *
     * @param mapWritable
     * @throws IOException
     */
    // TODO lots of room to improve html generation
    private void createMapWritableForHtml(Map<String, String> mapWritable) throws IOException {
        File htmlOutputDir = new File(getHtmlOutputDir());
        List<String> htmlFiles = new ArrayList<>();
        //get all generated files
        String[] files = htmlOutputDir.list();
        if (files != null) {
            for (String file : files) {
                String htmlFileName = htmlOutputDir.getPath() + File.separator + file;
                File htmlFile = new File(htmlFileName);
                // Only read regular files. soffice drops a ".soffice_profile" *directory*
                // into html_output; exists() is true for it, and getFileContent() then fails
                // with "Is a directory", which used to abort the whole document. Skip dirs.
                if (htmlFile.isFile()) {
                    if ("html".equalsIgnoreCase(Util.getExtension(htmlFile.getName()))) {
                        byte[] htmlBytes = Util.getFileContent(htmlFileName);
                        mapWritable.put(ParameterProcessing.NATIVE_AS_HTML_NAME, Base64.getUrlEncoder().encodeToString(htmlBytes));
                    } else {
                        byte[] htmlBytes = Util.getFileContent(htmlFileName);
                        String key = ParameterProcessing.NATIVE_AS_HTML + "_" + file;
                        mapWritable.put(key, Base64.getUrlEncoder().encodeToString(htmlBytes));

                        htmlFiles.add(file);
                    }
                }
            }
        }

        if (htmlFiles.size() > 0) {
            StringBuilder sb = new StringBuilder();
            for (String file : htmlFiles) {
                sb.append(file).append(",");
            }

            mapWritable.put(ParameterProcessing.NATIVE_AS_HTML, sb.toString());
        }
    }

    /**
     * Search metadata and file contents
     *
     * @param metadata
     * @return true if match is found else false
     */
//    private boolean isResponsive(Metadata metadata) throws IOException, ParseException {
//        // set true if search finds a match
//        boolean isResponsive = false;
//        // get culling parameters
//        String queryString = Project.getCurrentProject().getCullingAsTextBlock();
//        // TODO parse important parameters to mappers and reducers individually, not globally
//        IndexWriter writer = null;
//        ByteBuffersDirectory directory = null;
//        Analyzer analyzer = new StandardAnalyzer();
//        IndexWriterConfig config = new IndexWriterConfig(analyzer);
//
//        directory = new ByteBuffersDirectory();
//        // make a writer to create the index
//        writer = new IndexWriter(directory, config);
//        writer.addDocument(createDocument(metadata));
//        // close the writer to finish building the index
//        writer.close();
//
//        // TODO terrible!!! Side effect is putting file into Solr
//        // SolrIndex.getInstance().addBatchData(metadata);
//
//        if (queryString == null || queryString.trim().isEmpty()) {
//            return true;
//        }
//        DirectoryReader ireader = DirectoryReader.open(directory);
//        IndexSearcher isearcher = new IndexSearcher(ireader);
//        QueryParser parser = new QueryParser("content", analyzer);
//        String parsedQuery = parseQueryString(queryString);
//        Query query = parser.parse(parsedQuery);
//        TopDocs hits = isearcher.search(query, 1);
//        isResponsive = hits.scoreDocs.length > 0;
//        ireader.close();
//        directory.close();
//        return isResponsive;
//    }

    private void addToSolr(Metadata metadata) {
        SolrIndex.getInstance().addBatchData(metadata);
    }

    /**
     * Extracts document metadata. Text is part of it. Forensics information is
     * part of it.
     *
     * @return DocumentMetadata container receiving metadata.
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
        }  catch (Exception e) {
            LOGGER.severe("Failed to extract metadata from " + item.getFile());
        }
    }

//    private void extractJlFields(DiscoveryFile discoveryFile) {
//        LineIterator it = null;
//        try {
//            it = FileUtils.lineIterator(discoveryFile.getPath(), "UTF-8");
//            while (it.hasNext()) {
//                DocumentMetadata metadata = new DocumentMetadata();
//                String jsonAsString = it.nextLine();
//                String htmlText = JsonParser.getJsonField(jsonAsString, "extracted_text");
//                String text = Jsoup.parse(htmlText).text();
//                // text metadata fields
//                metadata.set(DocumentMetadataKeys.DOCUMENT_TEXT, text);
//                metadata.setContentType("application/jl");
//                // other necessary metadata fields
//                metadata.setOriginalPath(getOriginalDocumentPath(discoveryFile));
//                metadata.setHasAttachments(discoveryFile.isHasAttachments());
//                metadata.setHasParent(discoveryFile.isHasParent());
//                metadata.setCustodian(Project.getCurrentProject().getCurrentCustodian());
//                writeMetadata(discoveryFile, metadata);
//                SolrIndex.getInstance().addBatchData(metadata);
//            }
//        } catch (Exception e) {
//            LOGGER.error("Problem with JSON line", e);
//        } finally {
//            it.close();
//        }
//    }

    private void enrichMetadata(DocumentMetadata metadata) {
        addPii(metadata);
        addSummary(metadata);
    }
    private void addPii(DocumentMetadata metadata) {
        // Extract PII if required
        String documentText = metadata.getDocumentText();
        if (options.isPiiActive() &&
                Stats.getInstance().getPiiDocumentsProcessed() < options.getPiiLimit()) {
            String extractedPii = "";
            if (options.isPiiInabia()) {
                String piiToken = options.getPiiToken();
                ExtractPiiInabia extractor = new ExtractPiiInabia(piiToken);
                extractedPii = extractor.extractPiiAsString(documentText);
            } else {
                String key = options.getAwsAccessKeyId();
                String secretKey = options.getAwsSecretAccessKey();
                //new ExtractPiiAwsCLI().extractPiiAsString(documentText);
                extractedPii = new ExtractPiiAws(key, secretKey).extractPIIBySegment(documentText).toString();
            }
            if (!extractedPii.isEmpty()) {
                metadata.addField(DocumentMetadataKeys.EXTRACTED_PII, extractedPii);
                Stats.getInstance().incrementPiiDocsFound();
            }
            Stats.getInstance().incrementPiiDocs();
            // TODO make char count more precise
            Stats.getInstance().incrementPiiCharUnit();
        }
    }
    private void addSummary(DocumentMetadata metadata) {
        // Add summary if required
        String documentText = metadata.getDocumentText();
        if (options.isSummarizeActive() &&
                Stats.getInstance().getSummaryDocumentsProcessed() < options.getSummarizeLimit()) {
            String summary = "";
            SummarizeText summarizer = new SummarizeText();
            summary = summarizer.summarizeText(documentText, options.getSummarizeModel());
            if (!summary.isEmpty()) {
                metadata.addField(DocumentMetadataKeys.SUMMARY, summary);
            }
            Stats.getInstance().incrementSummaryDocumentProcessed();
        }
    }
}