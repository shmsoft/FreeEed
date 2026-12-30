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

import org.freeeed.services.Project;
import org.freeeed.services.Settings;

/**
 * The project options the per-document step needs, read once when a run starts.
 *
 * The per-document step takes its options from here and not from the current project, so that
 * what it does depends only on what it is given.
 */
public final class ProcessingOptions {

    private final boolean removeSystemFiles;
    private final boolean ocrEnabled;
    private final boolean createPdf;
    private final boolean preview;
    private final boolean piiActive;
    private final int piiLimit;
    private final boolean piiInabia;
    private final String piiToken;
    private final String awsAccessKeyId;
    private final String awsSecretAccessKey;
    private final boolean summarizeActive;
    private final int summarizeLimit;
    private final String summarizeModel;

    private ProcessingOptions(Project project, Settings settings) {
        removeSystemFiles = project.isRemoveSystemFiles();
        ocrEnabled = project.isOcrEnabled();
        createPdf = project.isCreatePDF();
        preview = project.isPreview();
        piiActive = project.isPiiActive();
        piiLimit = project.getPiiLimit();
        piiInabia = project.isPiiInabia();
        piiToken = project.getPiiToken();
        awsAccessKeyId = settings.getAccessKeyId();
        awsSecretAccessKey = settings.getSecretAccessKey();
        summarizeActive = project.isSummarizeActive();
        summarizeLimit = project.getSummarizeLimit();
        summarizeModel = project.getSummarizeModel();
    }

    /** The options of the current project, as they are now. */
    public static ProcessingOptions ofCurrentProject() {
        return new ProcessingOptions(Project.getCurrentProject(), Settings.getSettings());
    }

    public boolean isRemoveSystemFiles() {
        return removeSystemFiles;
    }

    public boolean isOcrEnabled() {
        return ocrEnabled;
    }

    public boolean isCreatePdf() {
        return createPdf;
    }

    public boolean isPreview() {
        return preview;
    }

    public boolean isPiiActive() {
        return piiActive;
    }

    public int getPiiLimit() {
        return piiLimit;
    }

    public boolean isPiiInabia() {
        return piiInabia;
    }

    public String getPiiToken() {
        return piiToken;
    }

    public String getAwsAccessKeyId() {
        return awsAccessKeyId;
    }

    public String getAwsSecretAccessKey() {
        return awsSecretAccessKey;
    }

    public boolean isSummarizeActive() {
        return summarizeActive;
    }

    public int getSummarizeLimit() {
        return summarizeLimit;
    }

    public String getSummarizeModel() {
        return summarizeModel;
    }
}
