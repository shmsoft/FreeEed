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

import org.freeeed.mr.MetadataWriter;

import java.util.concurrent.atomic.AtomicLong;

/**
 * What one processing run shares between the code that lists documents and the code that
 * processes them: the options, the numbering of items, and where output goes.
 */
public final class ProcessingRun {

    private final ProcessingOptions options;
    private final MetadataWriter metadataWriter;
    private final AtomicLong lastItemId = new AtomicLong();

    public ProcessingRun(ProcessingOptions options, MetadataWriter metadataWriter) {
        this.options = options;
        this.metadataWriter = metadataWriter;
    }

    public ProcessingOptions getOptions() {
        return options;
    }

    public MetadataWriter getMetadataWriter() {
        return metadataWriter;
    }

    /** The id for the next item listed: 1, 2, 3 and so on, in the order of listing. */
    public long nextItemId() {
        return lastItemId.incrementAndGet();
    }
}
