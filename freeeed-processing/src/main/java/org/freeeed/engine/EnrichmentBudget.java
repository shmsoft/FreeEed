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

/**
 * The limits on how many documents of a run are sent to the optional AI steps, and the count
 * of those that were. Handed to the per-document step so that it keeps no count of its own.
 */
public interface EnrichmentBudget {

    /** Whether another document may have personal information extracted, given the limit. */
    boolean piiAllowed(int limit);

    /**
     * Records that one document had personal information extracted.
     *
     * @param found whether any was found in it
     */
    void piiProcessed(boolean found);

    /** Whether another document may be summarised, given the limit. */
    boolean summaryAllowed(int limit);

    /** Records that one document was summarised. */
    void summaryProcessed();
}
