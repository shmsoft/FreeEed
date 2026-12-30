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

import java.util.ServiceLoader;

/**
 * Finds the executor for the processing engine named in a project.
 */
public final class ItemExecutors {

    private ItemExecutors() {
    }

    /**
     * @param engineName the processing engine named in the project
     * @return the executor of that name, or null if there is none. "Standard" is always there.
     * Any other is looked up among the {@link ItemExecutor} services on the class path.
     */
    public static ItemExecutor forEngine(String engineName) {
        if (SerialExecutor.NAME.equalsIgnoreCase(engineName)) {
            return new SerialExecutor();
        }
        for (ItemExecutor executor : ServiceLoader.load(ItemExecutor.class)) {
            if (executor.getName().equalsIgnoreCase(engineName)) {
                return executor;
            }
        }
        return null;
    }
}
