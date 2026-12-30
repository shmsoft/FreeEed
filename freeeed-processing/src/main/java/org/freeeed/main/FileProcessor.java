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

import org.freeeed.data.index.LuceneIndex;
import org.freeeed.engine.ProcessingItem;
import org.freeeed.engine.ProcessingRun;
import org.freeeed.mr.MetadataWriter;
import org.freeeed.services.Project;

import java.io.IOException;

/**
 * Base of the classes that list the documents of a container (a staged zip, a folder, an
 * e-mail file) and hand each one to the processing run.
 */
public abstract class FileProcessor {

    protected final ProcessingRun run;
    protected String zipFileName;
    protected String singleFileName;
    protected MetadataWriter metadataWriter;

    /**
     * @param run the processing run this processor is part of
     */
    public FileProcessor(ProcessingRun run) {
        this.run = run;
    }

    /**
     * The constructor as it was before a run was passed in. Kept, with
     * {@link #processFileEntry(DiscoveryFile)} and the two path methods below it, only so that
     * an older subclass, which this change leaves as it is, still compiles. Nothing else uses
     * them.
     */
    public FileProcessor(MetadataWriter metadataWriter, LuceneIndex luceneIndex) {
        this(ProcessingRuns.startSerial(metadataWriter));
        this.metadataWriter = metadataWriter;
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

    public String getZipFileName() {
        return zipFileName;
    }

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
     * List the documents of the container and hand each one over.
     *
     * @param hasAttachments
     * @param hash
     * @throws IOException
     * @throws InterruptedException
     */
    abstract public void process(boolean hasAttachments, String hash) throws IOException, InterruptedException;

    /**
     * Hand one document to the processing run.
     *
     * @param item the document.
     * @throws IOException          on any IO problem.
     * @throws InterruptedException if the thread is interrupted while it waits.
     */
    protected void processFileEntry(ProcessingItem item)
            throws IOException, InterruptedException {
        run.submit(item);
    }
}
