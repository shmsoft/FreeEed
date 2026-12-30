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

import org.apache.commons.io.FileUtils;

import java.io.File;
import java.io.IOException;

/**
 * The default executor: each item is processed, and its result handled, on the thread that
 * submits it, before {@link #submit} returns. One document at a time, in the order listed.
 */
public final class SerialExecutor implements ItemExecutor {

    public static final String NAME = "Standard";

    private DocumentProcessor processor;
    private ResultHandler results;
    private File workDir;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public void start(DocumentProcessor processor, ResultHandler results, File workRoot) {
        this.processor = processor;
        this.results = results;
        // One document at a time needs one work directory.
        this.workDir = workRoot;
    }

    @Override
    public void submit(ProcessingItem item) throws IOException, InterruptedException {
        try {
            FileUtils.deleteDirectory(workDir);
            FileUtils.forceMkdir(workDir);
            results.handle(processor.process(item, workDir));
        } finally {
            FileUtils.deleteQuietly(workDir);
            item.discardTemporaryDir();
        }
    }

    @Override
    public void awaitIdle() {
        // Nothing is ever in flight once submit has returned.
    }

    @Override
    public void shutdown() {
    }
}
