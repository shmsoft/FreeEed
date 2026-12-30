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

import org.freeeed.engine.DocumentProcessor;
import org.freeeed.engine.ItemExecutor;
import org.freeeed.engine.ProcessingOptions;
import org.freeeed.engine.ProcessingRun;
import org.freeeed.engine.SerialExecutor;
import org.freeeed.mr.MetadataWriter;
import org.freeeed.services.Project;
import org.freeeed.services.Settings;

import java.io.File;

/**
 * Puts a processing run together from the current project and settings.
 */
public final class ProcessingRuns {

    private ProcessingRuns() {
    }

    /**
     * Starts the executor and returns the run that feeds it.
     *
     * @param executor the executor to use, not yet started
     * @param metadataWriter where the output is written
     */
    public static ProcessingRun start(ItemExecutor executor, MetadataWriter metadataWriter) {
        ProcessingOptions options = ProcessingOptions.ofCurrentProject();
        executor.start(new DocumentProcessor(options, new StatsEnrichmentBudget()),
                new OutputCollector(metadataWriter),
                new File(Settings.getSettings().getHTMLDir()));
        return new ProcessingRun(executor, () -> Project.getCurrentProject().isStopThePresses());
    }

    /** A run that processes one document at a time. */
    public static ProcessingRun startSerial(MetadataWriter metadataWriter) {
        return start(new SerialExecutor(), metadataWriter);
    }
}
