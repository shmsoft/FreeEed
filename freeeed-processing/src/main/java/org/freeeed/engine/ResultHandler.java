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

/**
 * Receives the result of every item, one at a time and in the order the items were submitted.
 *
 * Three things depend on that order and are therefore done here, not in the per-document step:
 * giving out document ids, choosing the master of a set of duplicates, and writing the output.
 */
public interface ResultHandler {

    void handle(ProcessingResult result) throws IOException, InterruptedException;
}
