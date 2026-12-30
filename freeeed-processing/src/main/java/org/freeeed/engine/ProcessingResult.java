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

import org.freeeed.main.DocumentMetadata;

import java.io.File;

/**
 * What the per-document step produced for one item. A value: nothing has been written to the
 * output, numbered or indexed yet. That is done with the result, by a {@link ResultHandler}.
 */
public final class ProcessingResult {

    private final ProcessingItem item;
    private final DocumentMetadata metadata;
    private final boolean leftOut;
    private final boolean hashed;
    private final String error;
    private final File imageFile;
    private final File previewFile;
    private final boolean previewFailed;
    private final String previewError;

    private ProcessingResult(Builder builder) {
        item = builder.item;
        metadata = builder.metadata;
        leftOut = builder.leftOut;
        hashed = builder.hashed;
        error = builder.error;
        imageFile = builder.imageFile;
        previewFile = builder.previewFile;
        previewFailed = builder.previewFailed;
        previewError = builder.previewError;
    }

    static Builder builder(ProcessingItem item, DocumentMetadata metadata) {
        return new Builder(item, metadata);
    }

    public ProcessingItem getItem() {
        return item;
    }

    /** The metadata of the document, the extracted text included. It has no document id yet. */
    public DocumentMetadata getMetadata() {
        return metadata;
    }

    /** The extracted text, or null if none was extracted. */
    public String getText() {
        return metadata.getDocumentText();
    }

    /** True for a document that is not to appear in the output at all (a system file). */
    public boolean isLeftOut() {
        return leftOut;
    }

    /**
     * True when the step got as far as hashing the document. Only such a document is given a
     * document id and checked against the duplicates seen so far.
     */
    public boolean isHashed() {
        return hashed;
    }

    /** Why extraction failed, or null if it did not. A failed document is still written out. */
    public String getError() {
        return error;
    }

    /** The PDF image of the document, or null if none was made. */
    public File getImageFile() {
        return imageFile;
    }

    /** The HTML preview of the document, or null if none was made. */
    public File getPreviewFile() {
        return previewFile;
    }

    /** True when a preview was attempted and failed. {@link #getPreviewError()} says why. */
    public boolean isPreviewFailed() {
        return previewFailed;
    }

    /** The message of the preview failure. Can be null even when the preview failed. */
    public String getPreviewError() {
        return previewError;
    }

    static final class Builder {
        private final ProcessingItem item;
        private final DocumentMetadata metadata;
        private boolean leftOut;
        private boolean hashed;
        private String error;
        private File imageFile;
        private File previewFile;
        private boolean previewFailed;
        private String previewError;

        private Builder(ProcessingItem item, DocumentMetadata metadata) {
            this.item = item;
            this.metadata = metadata;
        }

        Builder leftOut() {
            this.leftOut = true;
            return this;
        }

        Builder hashed() {
            this.hashed = true;
            return this;
        }

        Builder error(String error) {
            this.error = error;
            return this;
        }

        Builder imageFile(File imageFile) {
            this.imageFile = imageFile;
            return this;
        }

        Builder previewFile(File previewFile) {
            this.previewFile = previewFile;
            return this;
        }

        Builder previewFailed(String previewError) {
            this.previewFailed = true;
            this.previewError = previewError;
            return this;
        }

        ProcessingResult build() {
            return new ProcessingResult(this);
        }
    }
}
