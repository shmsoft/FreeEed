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

import java.io.File;
import java.io.IOException;
import java.util.logging.Logger;

import org.freeeed.engine.ProcessingItem;
import org.freeeed.engine.ProcessingRun;
import org.freeeed.services.Project;
import org.freeeed.services.Settings;
import org.freeeed.services.Util;
import org.freeeed.util.LogFactory;


/**
 * Process email files
 */
public class EmlFileProcessor extends FileProcessor {
    private final static Logger LOGGER = LogFactory.getLogger(EmlFileProcessor.class.getName());
    
    /**
     * @param singleFileName path to the e-mail file
     * @param run the processing run this processor is part of
     */
    public EmlFileProcessor(String singleFileName, ProcessingRun run) {
        super(run);
        this.singleFileName = singleFileName;
    }

    /**
     * Process the file as a document with no parent.
     *
     * @throws IOException
     * @throws InterruptedException
     */
    @Override
    public void process(boolean hasAttachments, String hash) throws IOException, InterruptedException {
        process(hasAttachments, ProcessingItem.NO_PARENT);
    }

    /**
     * Process the file.
     *
     * @param hasAttachments whether attachments of this file follow it
     * @param parentItemId the item this file is attached to, or {@link ProcessingItem#NO_PARENT}
     * @return the id of the item made for this file, for its attachments to refer to
     */
    public long process(boolean hasAttachments, long parentItemId) throws IOException, InterruptedException {
        String emailPath = getSingleFileName();
        String emailName = new File(emailPath).getName();
        // TODO this is a little more complex, there are attachments without extensions
        // if the file already has an extension - then it is an attachment
        String ext = Util.getExtension(emailName);
        if (ext.isEmpty()) {
            emailName += ".eml";
        }

        LOGGER.fine("Processing eml file with path: " + emailPath + ", name: " + emailName);
        File emailFile = new File(emailPath);
        long itemId = run.nextItemId();
        processFileEntry(ProcessingItem.builder(itemId, emailFile, emailName)
                .originalPath(originalPath(emailFile))
                .custodian(Project.getCurrentProject().getCurrentCustodian())
                .hasAttachments(hasAttachments)
                .parentItemId(parentItemId)
                .build());
        return itemId;
    }

    private static String originalPath(File emailFile) {
        // Point at the ACTUAL on-disk file, not a name rebuilt from the original name.
        // On Windows the JPST extractor (PstProcessor.extractEmails) writes messages with no
        // extension (e.g. "1"), while process() appends ".eml" to the original name --
        // so rebuilding from the original name ("1.eml") points at a file that does not exist and
        // Review reports "native file not found" (issue #580). The physical path is correct on
        // both platforms (on *nix, readpst -e already writes "1.eml", so this is unchanged there).
        return emailFile.getPath().substring(Settings.getSettings().getPSTDir().length() + 1);
    }
}
