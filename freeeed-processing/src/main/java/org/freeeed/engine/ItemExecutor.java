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

import java.io.File;
import java.io.IOException;

/**
 * Runs the per-document step for the items of a processing run.
 *
 * The code that lists documents hands each item to {@link #submit}. The executor decides when
 * and where {@link DocumentProcessor#process} runs for it, and passes every result to the
 * {@link ResultHandler}.
 *
 * What every executor must keep:
 * <ul>
 * <li>Results reach the handler one at a time, in the order the items were submitted. Document
 * ids, duplicate masters and the order of the output all follow from it.</li>
 * <li>Each call of the per-document step gets a work directory that exists, is empty, and is
 * used by no other call at the same time. The files a result points to are in it, so it is
 * removed only after the result has been handled.</li>
 * <li>Once the result of an item has been handled, the executor calls
 * {@link ProcessingItem#discardTemporaryDir}.</li>
 * <li>{@link #submit} may block. That is how an executor holds back the listing of documents
 * when it has enough work in hand.</li>
 * <li>The file of an item is read from the time it is submitted until its result has been
 * handled. {@link #awaitIdle} returns only when that is over for every item submitted so far, so
 * the lister calls it before it removes files that submitted items point to.</li>
 * </ul>
 *
 * The executor is chosen by the processing engine named in the project; see
 * {@link ItemExecutors}. {@link SerialExecutor} is the default.
 */
public interface ItemExecutor {

    /** The name of the processing engine this executor implements, as written in a project. */
    String getName();

    /**
     * Called once, before any item is submitted.
     *
     * @param processor the per-document step
     * @param results where every result goes
     * @param workRoot a directory the executor may use for the work directories it hands out
     */
    void start(DocumentProcessor processor, ResultHandler results, File workRoot);

    /** Hands one item over for processing. May block; may process the item before it returns. */
    void submit(ProcessingItem item) throws IOException, InterruptedException;

    /** Returns when the result of every item submitted so far has been handled. */
    void awaitIdle() throws IOException, InterruptedException;

    /** Called once, when the run is over. No item is submitted after it. */
    void shutdown();
}
