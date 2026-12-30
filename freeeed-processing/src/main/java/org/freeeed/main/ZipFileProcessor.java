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

import org.apache.commons.io.FileUtils;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.apache.tika.metadata.Metadata;
import org.freeeed.engine.ProcessingItem;
import org.freeeed.engine.ProcessingRun;
import org.freeeed.services.Util;
import org.freeeed.services.Project;
import org.freeeed.services.Stats;

import org.freeeed.mr.MetadataWriter;

import org.freeeed.util.LogFactory;
import org.freeeed.util.MboxToEmlConverter;

/**
 * Process zip files
 *
 * @author mark
 */
public class ZipFileProcessor extends FileProcessor {

    private final static Logger LOGGER = LogFactory.getLogger(ZipFileProcessor.class.getName());
    static private final int BUFFER = 4096;
    private final byte data[] = new byte[BUFFER];

    /**
     * @param zipFileName path to the zip file
     * @param run the processing run this processor is part of
     */
    public ZipFileProcessor(String zipFileName, ProcessingRun run) {
        super(run);
        this.zipFileName = zipFileName;
//        TFile.setDefaultArchiveDetector(new TArchiveDetector("zip"));
//
//        TConfig.get().setArchiveDetector(
//                new TArchiveDetector(
//                        "zip",
//                        new JarDriver(IOPoolLocator.SINGLETON)));
    }

    /**
     * Unpack zip file, cull, emit map with responsive files
     *
     * @param isAttachment
     * @throws IOException
     * @throws InterruptedException
     */
    @Override
    public void process(boolean isAttachment, String hash) throws IOException, InterruptedException {
        LOGGER.fine("Processing with JavaZip");
        Stats.getInstance().setZipFileForProcessing(getZipFileName());
        processWithZipStream();
    }

    public static boolean isZip(String fileName) {
        LOGGER.fine("Determine isPST for file " + fileName);
        boolean isZip = false;
        String ext = Util.getExtension(fileName);
        if ("zip".equalsIgnoreCase(ext)) {
            isZip = true;
        }
        return isZip;
    }

    private void processWithZipStream()
            throws IOException, InterruptedException {
        try (FileInputStream fileInputStream = new FileInputStream(getZipFileName()); 
                ZipInputStream zipInputStream = new ZipInputStream(new BufferedInputStream(fileInputStream))) {

            // loop through each entry in the zip file
            ZipEntry zipEntry;
            while ((zipEntry = zipInputStream.getNextEntry()) != null) {
                try {
                    // process zip file and extract metadata using Tika
                    processZipEntry(zipInputStream, zipEntry);
                } catch (Exception e) {
                    // Log to the application log (not stdout) so a failure is actually visible.
                    // Previously this printed to System.out and was lost, hiding the exception
                    // that aborted PST collection. Continue with the next zip entry.
                    LOGGER.log(java.util.logging.Level.SEVERE,
                            "Error processing zip entry in " + getZipFileName(), e);
                    Metadata metadata = new Metadata();
                    metadata.set(DocumentMetadataKeys.PROCESSING_EXCEPTION, e.getMessage());
                    metadata.set(DocumentMetadataKeys.DOCUMENT_ORIGINAL_PATH, getZipFileName());
                    //emitAsMap(getZipFileName(), metadata);
                }
            }
        }
    }

    /**
     * Uncompress zip file then process according to file format
     *
     * @param isAttachment is this an attachment or loose file
     * @param hash hash of the parent
     * @throws IOException
     * @throws InterruptedException
     */
    public void processWithTrueZip(boolean isAttachment, String hash)
            throws IOException, InterruptedException {
        Project project = Project.getCurrentProject();
        // now we pass custodian name through the inventory file
        // TODO
        project.setCurrentCustodian("TODO");
//        TFile tfile = new TFile(getZipFileName());
//        try {
//            processArchivesRecursively(tfile, isAttachment, hash);
//        } catch (IOException | InterruptedException e) {
//            Metadata metadata = new Metadata();
//            logger.error("Error in staging", e);
//            metadata.set(DocumentMetadataKeys.PROCESSING_EXCEPTION, e.getMessage());
//            metadata.set(DocumentMetadataKeys.DOCUMENT_ORIGINAL_PATH, getZipFileName());
//            emitAsMap(getZipFileName(), metadata);
//        }
//        TFile.umount(true);
        if (Project.getCurrentProject().isEnvHadoop()) {
            new File(getZipFileName()).delete();
        }
    }

//    private void processArchivesRecursively(TFile tfile, boolean isAttachment, String hash)
//            throws IOException, InterruptedException {
//        // Take care of special cases
//        // TODO do better archive handling
//        // tfile = treatAsNonArchive(tfile);
//        if ((tfile.isDirectory() || tfile.isArchive())) {
//            TFile[] files = tfile.listFiles();
//            if (files != null) {
//                for (TFile file : files) {
//                    processArchivesRecursively(file, isAttachment, hash);
//                }
//            }
//        } else {
//            try {
//                updateProgressUI();
//                String tempFile = writeTrueZipEntry(tfile);
//                // hack
//                // TODO - deal with unwanted archiving
//                if (!(new File(tempFile).exists())) {
//                    logger.warn("Unwanted archive level skipped: " + tempFile);
//                    return;
//                }
//
//                if (PstProcessor.isPST(tempFile)) {
//                    new PstProcessor(tempFile, run).process();
////                } else if (NSFProcessor.isNSF(tempFile)) {
////                    new NSFProcessor(tempFile, metadataWriter, getLuceneIndex()).process();
//                } else {
//                    String originalFileName = tfile.getPath();
//
//                    if (originalFileName.startsWith(getZipFileName())) {
//                        originalFileName = originalFileName.substring(getZipFileName().length() + 1);
//                    }
//                    // TODO need to get comment from tfile
//                    DiscoveryFile discoveryFile = new DiscoveryFile(tempFile, originalFileName, isAttachment, hash);
//                    discoveryFile.setCustodian("Need custodian!");
//                    processFileEntry(discoveryFile);
//                }
//            } catch (Exception e) {
//                logger.error("Problem processing zip file: ", e);
//
//                Metadata metadata = new Metadata();
//                metadata.set(DocumentMetadataKeys.PROCESSING_EXCEPTION, e.getMessage());
//                metadata.set(DocumentMetadataKeys.DOCUMENT_ORIGINAL_PATH, getZipFileName());
//                emitAsMap(getZipFileName(), metadata);
//            }
//        }
  //  }
//        private void updateProgressUI() {
//        ProcessProgressUI ui = ProcessProgressUI.getInstance();
//        if (ui != null) {
//            ui.updateProgress(Stats.getInstance().getCurrentItemCount());
//        }
//    }

    private void processZipEntry(ZipInputStream zipInputStream, ZipEntry zipEntry) throws Exception {
        // uncompress and write to temporary file
        String tempFile = writeZipEntry(zipInputStream, zipEntry);
        // the directory writeZipEntry made for this entry alone
        File tempDir = new File(tempFile).getParentFile();
        // this file can be mbox file and the file can be extracted and processed separately
        if(tempFile.endsWith(".mbox")){
            File outputDir = new File(Project.getCurrentProject().getMboxOutputDir());
            if(!outputDir.exists())
            {
                outputDir.mkdirs();
            }
            List<String> emailFiles;
            try {
                emailFiles = MboxToEmlConverter.convertMboxToEml(tempFile, zipEntry.getName(), outputDir.getPath());
            } finally {
                // the messages are now files of their own; the copy of the mailbox is done with
                FileUtils.deleteQuietly(tempDir);
            }
            for (String eml : emailFiles) {
                processSingleFile(eml, eml, null);
            }
        }else {
            processSingleFile(tempFile, zipEntry.getName(), tempDir);
        }
    }

    /**
     * @param tempDir the directory made to hold this file alone, to be removed when the file is
     * done with; null if there is none
     */
    private void processSingleFile(String tempFile, String fileName, File tempDir) throws Exception {
        if (PstProcessor.isPST(tempFile)) {
            try {
                new PstProcessor(tempFile, run).process();
            } finally {
                // the mailbox has been unpacked and its messages handed over
                run.awaitIdle();
                FileUtils.deleteQuietly(tempDir);
            }
        } else {
            processFileEntry(ProcessingItem.builder(run.nextItemId(), new File(tempFile), fileName)
                    .custodian(Project.getCurrentProject().getCurrentCustodian())
                    .temporaryDir(tempDir)
                    .build());
        }
    }

    /**
     *
     * @param tfile
     * @return
     * @throws IOException
     */
//    private String writeTrueZipEntry(TFile tfile)
//            throws IOException {
//        TFileInputStream fileInputStream = null;
//        String tempFileName = null;
//        BufferedOutputStream bufferedOutputStream = null;
//        try {
//            logger.trace("Extracting file: {}", tfile.getName());
//            fileInputStream = new TFileInputStream(tfile);
//            Metadata metadata = new Metadata();
//            metadata.set(DocumentMetadataKeys.DOCUMENT_ORIGINAL_PATH, tfile.getName());
//            int count;
//
//            String tmpDir = Settings.getSettings().getTmpDir();
//            new File(tmpDir).mkdirs();
//            tempFileName = tmpDir + createTempFileName(tfile.getName());
//            FileOutputStream fileOutputStream = new FileOutputStream(tempFileName);
//            bufferedOutputStream = new BufferedOutputStream(fileOutputStream, BUFFER);
//            while ((count = fileInputStream.read(data, 0, BUFFER)) != -1) {
//                bufferedOutputStream.write(data, 0, count);
//            }
//        } catch (Exception e) {
//            e.printStackTrace(System.out);
//        } finally {
//            if (fileInputStream != null) {
//                fileInputStream.close();
//            }
//            if (bufferedOutputStream != null) {
//                bufferedOutputStream.flush();
//                bufferedOutputStream.close();
//            }
//        }
//        logger.trace("Extracted to {}, size = {}", tempFileName, new File(tempFileName).length());
//        return tempFileName;
//    }

    private String writeZipEntry(ZipInputStream zipInputStream, ZipEntry zipEntry) throws IOException {
        LOGGER.fine("Extracting: " + zipEntry);

        // start collecting metadata
        Metadata metadata = new Metadata();
        metadata.set(DocumentMetadataKeys.DOCUMENT_ORIGINAL_PATH, zipEntry.toString());

        // write the extracted file to disk
        int count;
        Path tempDirPath = Files.createTempDirectory(null);
        Path tempFile = Files.createTempFile(tempDirPath, "freeeed", createTempFileName(zipEntry.getName()));
        //String tempFileName = Settings.getSettings().getTmpDir() + createTempFileName(zipEntry.getName());
        String tempFileName = tempFile.toString();
        FileOutputStream fileOutputStream = new FileOutputStream(tempFileName);
        try (BufferedOutputStream bufferedOutputStream = new BufferedOutputStream(fileOutputStream, BUFFER)) {
            while ((count = zipInputStream.read(data, 0, BUFFER)) != -1) {
                bufferedOutputStream.write(data, 0, count);
            }
            bufferedOutputStream.flush();
        }

        LOGGER.fine("Extracted to, size " + tempFileName + " " + new File(tempFileName).length());
        return tempFileName;
    }

    /**
     * Create temp filename on disk used to hold uncompressed zipped file data
     *
     * @param fileName
     * @return
     */
    private String createTempFileName(String fileName) {
        return "temp." +  Util.getExtension(fileName);
    }

    /**
     * Create a map
     *
     * @param metadata Tika class of key/value pairs to place in map
     * @return MapWritable with key/value pairs added
     */
    private Map<String, String> createMapWritable(Metadata metadata) {
        Map<String, String> mapWritable = new HashMap<String, String>();
        String[] names = metadata.names();
        for (String name : names) {
            String value = metadata.get(name);
            // TODO how could value be null? (but it did happen to me)
            if (value == null) {
                value = "";
            }
            mapWritable.put(name, value);
        }
        return mapWritable;
    }

    /**
     * Emit the map with all metadata, native, and text
     *
     * @throws IOException
     * @throws InterruptedException
     */
    @SuppressWarnings("unchecked")
    private void emitAsMap(String fileName, Metadata metadata) throws IOException, InterruptedException {
        // TODO is this ever called?
        LOGGER.fine("fileName, metadata " +  fileName + metadata.toString());
        Map<String, String> mapWritable = createMapWritable(metadata);
        //MD5Hash key = MD5Hash.digest(new FileInputStream(fileName));
        //metadataWriter.processMap(mapWritable);
        // update stats
        Stats.getInstance().increaseItemCount();
    }
}
