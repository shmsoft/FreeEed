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

import java.io.IOException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

/**
 * What the code that lists the documents of a run needs: the numbering of items, and where to
 * hand each item over.
 */
public final class ProcessingRun {

    private final ItemExecutor executor;
    private final BooleanSupplier cancelled;
    private final AtomicLong lastItemId = new AtomicLong();

    /**
     * @param executor a started executor
     * @param cancelled says whether the user has stopped the run
     */
    public ProcessingRun(ItemExecutor executor, BooleanSupplier cancelled) {
        this.executor = executor;
        this.cancelled = cancelled;
    }

    /** The id for the next item listed: 1, 2, 3 and so on, in the order of listing. */
    public long nextItemId() {
        return lastItemId.incrementAndGet();
    }

    /** Hands an item over for processing. Once the run is stopped, items are dropped. */
    public void submit(ProcessingItem item) throws IOException, InterruptedException {
        if (cancelled.getAsBoolean()) {
            item.discardTemporaryDir();
            return;
        }
        executor.submit(item);
    }

    /**
     * Returns when every item submitted so far is done with. Call it before removing files
     * that submitted items point to.
     */
    public void awaitIdle() throws IOException, InterruptedException {
        executor.awaitIdle();
    }
}
