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

import org.freeeed.engine.ProcessingItem;
import org.freeeed.engine.ProcessingRun;
import org.freeeed.services.Project;
import org.freeeed.mr.MetadataWriter;
import org.freeeed.services.Settings;
import org.freeeed.services.Util;
import org.freeeed.util.LogFactory;

import java.io.File;
import java.io.IOException;
import java.util.logging.Logger;


/**
 * Investigate file for responsiveness to a query
 */
public class InvestigatorProcessor extends FileProcessor {
    private final static Logger LOGGER = LogFactory.getLogger(InvestigatorProcessor.class.getName());

    public InvestigatorProcessor(String singleFileName, ProcessingRun run) {
        super(run);
        this.singleFileName = singleFileName;
    }

    /**
     * Process file
     *
     * @throws IOException
     * @throws InterruptedException
     */
    @Override
    public void process(boolean hasAttachments, String hash) throws IOException, InterruptedException {
        String emailPath = getSingleFileName();
        String emailName = new File(emailPath).getName();
        // TODO this is a little more complex, there are attachments without extensions
        // if the file already has an extension - then it is an attachment
        String ext = Util.getExtension(emailName);
        if (ext.isEmpty()) {
            emailName += ".eml";
        }
        
        LOGGER.fine("Processing eml file with path: " + emailPath + ", name: " + emailName);
        String pathToEmail = emailPath.substring(Settings.getSettings().getPSTDir().length() + 1);
        processFileEntry(ProcessingItem.builder(run.nextItemId(), new File(emailPath), emailName)
                .originalPath(new File(pathToEmail).getParent() + File.separator + emailName)
                .custodian(Project.getCurrentProject().getCurrentCustodian())
                .hasAttachments(hasAttachments)
                .build());
    }
}
