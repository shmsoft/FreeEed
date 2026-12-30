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
import org.freeeed.data.index.SolrIndex;
import org.freeeed.engine.ProcessingResult;
import org.freeeed.engine.ResultHandler;
import org.freeeed.mr.MetadataWriter;
import org.freeeed.services.Project;
import org.freeeed.services.Stats;

import java.io.File;
import java.io.IOException;

/**
 * Does with each result what depends on the order of the documents: gives the document its
 * id, decides whether it is a duplicate of one seen before, sends it to the index, counts it,
 * and writes it to the output.
 */
public final class OutputCollector implements ResultHandler {

    private final MetadataWriter metadataWriter;

    public OutputCollector(MetadataWriter metadataWriter) {
        this.metadataWriter = metadataWriter;
    }

    @Override
    public void handle(ProcessingResult result) throws IOException, InterruptedException {
        if (result.isLeftOut()) {
            return;
        }
        DocumentMetadata metadata = result.getMetadata();
        if (result.isHashed()) {
            // the next document id, and the master if this is a duplicate
            metadata.acquireUniqueId();
        }
        if (result.getError() == null) {
            SolrIndex.getInstance().addBatchData(metadata);
            Stats.getInstance().increaseItemCount();
        }
        // A failure is recorded in the output, after the index has been given the document.
        if (result.getError() != null) {
            metadata.set(DocumentMetadataKeys.PROCESSING_EXCEPTION, result.getError());
        } else if (result.isPreviewFailed()) {
            metadata.set(DocumentMetadataKeys.PROCESSING_EXCEPTION, result.getPreviewError());
        } else if (result.getPreviewFile() != null) {
            try {
                File htmlFile = new File(Project.getCurrentProject().getHTMLOutputDir() + File.separator
                        + result.getItem().getOriginalName() + ".html");
                Files.createParentDirs(htmlFile);
                Files.copy(result.getPreviewFile(), htmlFile);
            } catch (Exception e) {
                metadata.set(DocumentMetadataKeys.PROCESSING_EXCEPTION, e.getMessage());
            }
        }
        metadataWriter.write(result.getItem(), metadata, result.getImageFile());
    }
}
