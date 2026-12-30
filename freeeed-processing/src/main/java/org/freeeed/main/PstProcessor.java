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
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Comparator;

import org.freeeed.engine.ProcessingItem;
import org.freeeed.engine.ProcessingRun;
import org.freeeed.services.Settings;
import org.freeeed.services.Util;
import org.freeeed.util.LogFactory;
import org.freeeed.util.OsUtil;

public class PstProcessor {

    private final String pstFilePath;
    private final ProcessingRun run;
    private static final int refreshInterval = 60000;
    private final static java.util.logging.Logger LOGGER = LogFactory.getLogger(PstProcessor.class.getName());

    /**
     * @param pstFilePath path to the mailbox file
     * @param run the processing run this processor is part of
     */
    public PstProcessor(String pstFilePath, ProcessingRun run) {
        this.pstFilePath = pstFilePath;
        this.run = run;
        LOGGER.fine("PST extraction with pstFilePath " + pstFilePath);
    }

    /**
     * Determine whether a given file is a Microsoft Outlook file. There are two tests here: firstly, the file must have
     * the extension of *.pst. That is because PST files are under our control, and we do not expect that they will come
     * in without *.pst extension. Other MS Outlook extension may be added later on. Secondly, we do the Unix 'file'
     * command, to confirm this test. We will not attempt the extraction if Unix does not recognize it. That's for *nix.
     * For Windows, we do the JPST tricks.
     *
     * @param fileName file path to be analyzed.
     * @return yes if file is a MS Outlook file, false if it is not.
     */
    public static boolean isPST(String fileName) {
        LOGGER.fine("Determine isPST for file " + fileName);
        boolean isPst = false;
        String ext = Util.getExtension(fileName);
        if ("pst".equalsIgnoreCase(ext) || "ost".equalsIgnoreCase(ext)) {
            if (OsUtil.isNix()) {
                String fileType = OsUtil.getFileType(fileName);
                LOGGER.fine("In *nix, file type is " + fileType);
                isPst = fileType.startsWith("Microsoft Outlook");
            } else if (OsUtil.isWindows()) {
                // TODO use JPST to verify PST type
                isPst = true;
            }
        }
        LOGGER.fine("isPst results: " + isPst);
        return isPst;
    }

    public void process() throws IOException, Exception {
        String outputDir = Settings.getSettings().getPSTDir();
        File pstDirFile = new File(outputDir);
        // The directory still holds the messages of the mailbox unpacked before this one.
        // Nothing may be reading them when it is emptied.
        run.awaitIdle();
        if (pstDirFile.exists()) {
            Util.deleteDirectory(pstDirFile);
        }
        try {
            extractEmails(outputDir);
            collectEmails(outputDir, false, ProcessingItem.NO_PARENT);
        } finally {
            // The unpacked messages are scratch: once each has been handled, they go.
            run.awaitIdle();
            FileUtils.deleteQuietly(pstDirFile);
        }
    }

    /**
     * Collect all emails in a directory, together with their attachments. Here is a calculation showing why it should
     * work. The largest PST may be 100GB, and the smallest average email size is 10KB. So the max number of emails we
     * can have is 10**7. If each file name is 100 bytes on the average, we will need 10^9 bytes to store this in a
     * sorted array. That is 1 GB, in the worst possible case. Therefore, it is safe to sort all files in one directory.
     *
     * @param emailDir - directory to collect emails from, or one extracted file
     * @param hasAttachments whether attachments of this file follow it
     * @param parentItemId the item this file is attached to, or {@link ProcessingItem#NO_PARENT}
     * @return for one extracted message or attachment, the id of the item made for it;
     * otherwise {@link ProcessingItem#NO_PARENT}
     * @throws IOException          on any problem reading those emails from the directory
     * @throws InterruptedException on any MR problem (throws by Context)
     */
    private long collectEmails(String emailDir, boolean hasAttachments, long parentItemId) throws IOException, InterruptedException {
        if (new File(emailDir).isFile()) {
            if (ZipFileProcessor.isZip(emailDir)) {
                ZipFileProcessor processor = new ZipFileProcessor(emailDir, run);
                processor.process(hasAttachments, null);
            } else {
                EmlFileProcessor fileProcessor = new EmlFileProcessor(emailDir, run);
                return fileProcessor.process(hasAttachments, parentItemId);
            }
        } else {
            File files[] = new File(emailDir).listFiles();
            if (files == null) {
                LOGGER.warning("No files in " + emailDir);
            } else {
                // update the stats counter for display
                Arrays.sort(files, new MailWithAttachmentsComparator());
                for (int f = 0; f < files.length; ++f) {
                    try {
                        int attachmentCount = getAttachmentCount(f, files);
                        if (attachmentCount == 0) {
                            collectEmails(files[f].getPath(), false, ProcessingItem.NO_PARENT);
                        } else {
                            LOGGER.fine("File with attachments " + files[f].getName() + " " + attachmentCount);
                            // The hash is not used. Reading the parent here means a parent that
                            // cannot be read is skipped together with its attachments, as before.
                            Util.createKeyHash(files[f], null);
                            long parentId = collectEmails(files[f].getPath(), true, ProcessingItem.NO_PARENT);
                            for (int a = 1; a <= attachmentCount; ++a) {
                                collectEmails(files[f + a].getPath(), false, parentId);
                            }
                            f += attachmentCount;
                        }
                    } catch (Exception e) {
                        // Forensic soundness: a single failed item must never abort the rest of
                        // the PST. Previously an exception here unwound the whole walk, so only the
                        // first folder ("All documents") was collected and every sibling folder
                        // (Inbox/Sent/Deleted/etc.) was silently dropped. Log and keep going.
                        LOGGER.log(java.util.logging.Level.WARNING,
                                "Skipping PST entry that failed to process: " + files[f].getPath(), e);
                    }
                }
            }
        }
        return ProcessingItem.NO_PARENT;
    }

    /**
     * Determine if the file in the array has attachments following it in order, and tell us the count.
     *
     * @param f     file position in the array.
     * @param files array of file to analyze.
     * @return 0 if there are no attachments, positive integer if there are some.
     */
    private int getAttachmentCount(int f, File[] files) {
        int attachmentCount = 0;
        for (int n = 1; n < files.length - 1 - f; ++n) {
            if (files[f].isFile()
                    && f + n < files.length
                    && files[f + n].isFile()
                    && files[f].getName().matches("\\d+")
                    && files[f + n].getName().startsWith(files[f].getName() + "-")) {
                attachmentCount = n;
            } else {
                break;
            }
        }
        return attachmentCount;
    }

    /**
     * Determine if the given file is an attachment to the given parent. This is determined by the parent having a name
     * like "23 and attachment - like "23-excel.xls".
     *
     * @param file   file whose name is to be analyzed for being a child.
     * @param parent parent file name to be analyzed for parenthood.
     * @return true if file is an attachment of parent.
     */
    private boolean isAttachment(File file, File parentFile) {
        return parentFile != null && file.getName().startsWith(parentFile.getName() + "-");
    }

    /**
     * Extract the emails with appropriate options.
     *
     * @param outputDir where to put extracted files
     * @throws java.io.IOException
     * @throws java.lang.Exception
     */
    public void extractEmails(String outputDir) throws IOException, Exception {
        boolean useJpst = !OsUtil.isNix() || Settings.getSettings().isUseJpst();
        if (!useJpst) {
            if (!OsUtil.hasReadpst()) {
                LOGGER.severe("Need to run readpst, but it is not present");
                return;
            }
        }
        new File(outputDir).mkdirs();
        if (useJpst) {
            String cmd = "java -jar proprietary_drivers" + File.separator + "jreadpst.jar "
                    + pstFilePath + " "
                    + outputDir + " false true";
            OsUtil.runCommand(cmd);
        } else {
            LOGGER.fine("Will use readpst...");
            String command = OsUtil.getReadPstExecutableLocation() + " " + "-e -D -b -S -o " + outputDir + " " + pstFilePath;
            OsUtil.runCommand(command);
            LOGGER.fine("readpst finished!");
        }
    }

    /**
     * Sort according to the file naming created by readpst.
     */
    class MailWithAttachmentsComparator implements Comparator<File> {

        @Override
        public int compare(File file1, File file2) {
            if (file1.isDirectory() || file2.isDirectory()) {
                return file1.getPath().compareTo(file2.getPath());
            }
            int comparePath = file1.getParent().compareTo(file2.getParent());
            if (comparePath != 0) {
                return comparePath;
            }
            String fileName1 = file1.getName();
            String fileName2 = file2.getName();

            try {
                int nfile1 = Integer.parseInt(fileName1);
                int nfile2 = Integer.parseInt(fileName2);
                return Integer.compare(nfile1, nfile2);
            } catch (NumberFormatException e) {
                // fall through and process attachments
            }
            try {
                int index1 = fileName1.indexOf('-');
                int nfile1 = getFileNameInt(fileName1);

                int index2 = fileName2.indexOf('-');
                int nfile2 = getFileNameInt(fileName2);

                if (nfile1 < nfile2) {
                    return -1;
                }
                if (nfile1 > nfile2) {
                    return 1;
                }
                if (index1 < 0) {
                    return -1;
                }
                if (index2 < 0) {
                    return 1;
                }
                return fileName1.compareTo(fileName2);
            } catch (NumberFormatException e) {
                LOGGER.warning("Unexpected problem parsing email file name");
                return fileName1.compareTo(fileName2);
            }
        }

        private int getFileNameInt(String fileName) {
            int index = fileName.indexOf('-');
            if (index > 0) {
                return Integer.parseInt(fileName.substring(0, index));
            } else {
                int extIndex = fileName.indexOf('.');
                if (extIndex > 0) {
                    fileName = fileName.substring(0, extIndex);
                }

                return Integer.parseInt(fileName);
            }
        }
    }
}
