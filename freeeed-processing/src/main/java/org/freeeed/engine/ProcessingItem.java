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

/**
 * One document to process, with everything the per-document step needs to know about it.
 *
 * An item is made when its container (a staged zip, a folder, a mailbox) is listed. It carries
 * its own custodian and, for an attachment, the id of its parent item, so that neither has to be
 * worked out later from the order in which documents happen to arrive.
 */
public final class ProcessingItem {

    /** The value of {@link #getParentItemId()} for an item that is not an attachment. */
    public static final long NO_PARENT = 0;

    private final long itemId;
    private final long parentItemId;
    private final File file;
    private final String originalName;
    private final String originalPath;
    private final String fullPath;
    private final String custodian;
    private final boolean hasAttachments;
    private final File temporaryDir;

    private ProcessingItem(Builder builder) {
        itemId = builder.itemId;
        parentItemId = builder.parentItemId;
        file = builder.file;
        originalName = builder.originalName;
        originalPath = builder.originalPath;
        fullPath = builder.fullPath;
        custodian = builder.custodian;
        hasAttachments = builder.hasAttachments;
        temporaryDir = builder.temporaryDir;
    }

    /**
     * @param itemId the position of the item in the listing of the run, starting at 1
     * @param file where the content of the document is now
     * @param originalName the name the document had in its container
     */
    public static Builder builder(long itemId, File file, String originalName) {
        return new Builder(itemId, file, originalName);
    }

    /** The position of the item in the listing of the run, starting at 1. Never reused in a run. */
    public long getItemId() {
        return itemId;
    }

    /** The item this one is attached to, or {@link #NO_PARENT}. */
    public long getParentItemId() {
        return parentItemId;
    }

    public boolean hasParent() {
        return parentItemId != NO_PARENT;
    }

    /** Where the content of the document is now. */
    public File getFile() {
        return file;
    }

    /** The name the document had in its container. */
    public String getOriginalName() {
        return originalName;
    }

    /** The path recorded as the source of the document. */
    public String getOriginalPath() {
        return originalPath;
    }

    /** The path recorded as the full path of the document. */
    public String getFullPath() {
        return fullPath;
    }

    public String getCustodian() {
        return custodian;
    }

    public boolean hasAttachments() {
        return hasAttachments;
    }

    /**
     * A directory that was made to hold the file of this item and nothing else, or null. It is
     * of no use once the result of the item has been handled.
     */
    public File getTemporaryDir() {
        return temporaryDir;
    }

    /** Removes the temporary directory of this item, if it has one. */
    public void discardTemporaryDir() {
        if (temporaryDir != null) {
            FileUtils.deleteQuietly(temporaryDir);
        }
    }

    public static final class Builder {
        private final long itemId;
        private final File file;
        private final String originalName;
        private long parentItemId = NO_PARENT;
        private String originalPath;
        private String fullPath;
        private String custodian = "";
        private boolean hasAttachments;
        private File temporaryDir;

        private Builder(long itemId, File file, String originalName) {
            this.itemId = itemId;
            this.file = file;
            this.originalName = originalName;
            this.originalPath = originalName;
            this.fullPath = file.getAbsolutePath();
        }

        public Builder parentItemId(long parentItemId) {
            this.parentItemId = parentItemId;
            return this;
        }

        public Builder originalPath(String originalPath) {
            this.originalPath = originalPath;
            return this;
        }

        public Builder fullPath(String fullPath) {
            this.fullPath = fullPath;
            return this;
        }

        public Builder custodian(String custodian) {
            this.custodian = custodian;
            return this;
        }

        public Builder hasAttachments(boolean hasAttachments) {
            this.hasAttachments = hasAttachments;
            return this;
        }

        /**
         * @param temporaryDir a directory made to hold the file of this item and nothing else;
         * it is removed once the result of the item has been handled
         */
        public Builder temporaryDir(File temporaryDir) {
            this.temporaryDir = temporaryDir;
            return this;
        }

        public ProcessingItem build() {
            return new ProcessingItem(this);
        }
    }
}
