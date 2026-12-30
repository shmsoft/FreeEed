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

import org.freeeed.engine.EnrichmentBudget;
import org.freeeed.services.Stats;

/**
 * Keeps the counts of the optional AI steps in the statistics of the application, where the
 * progress display reads them.
 */
public final class StatsEnrichmentBudget implements EnrichmentBudget {

    @Override
    public boolean piiAllowed(int limit) {
        return Stats.getInstance().getPiiDocumentsProcessed() < limit;
    }

    @Override
    public void piiProcessed(boolean found) {
        if (found) {
            Stats.getInstance().incrementPiiDocsFound();
        }
        Stats.getInstance().incrementPiiDocs();
        // TODO make char count more precise
        Stats.getInstance().incrementPiiCharUnit();
    }

    @Override
    public boolean summaryAllowed(int limit) {
        return Stats.getInstance().getSummaryDocumentsProcessed() < limit;
    }

    @Override
    public void summaryProcessed() {
        Stats.getInstance().incrementSummaryDocumentProcessed();
    }
}
