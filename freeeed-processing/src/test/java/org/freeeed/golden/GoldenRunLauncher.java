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
package org.freeeed.golden;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.freeeed.main.FreeEedMain;
import org.freeeed.main.ParameterProcessing;
import org.freeeed.services.Settings;
import org.freeeed.util.OsUtil;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;

/**
 * Runs one headless processing job in a JVM of its own, for {@link GoldenOutputTest}.
 *
 * A separate JVM gives every run the state a freshly started application has: the engine keeps
 * its document counter, duplicate table and settings in static fields, so two runs in one JVM
 * would not be independent.
 *
 * Usage: GoldenRunLauncher PROJECT_FILE CAPTURE_FILE
 */
public class GoldenRunLauncher {

    public static void main(String[] args) throws Exception {
        File projectFile = new File(args[0]);
        File captureFile = new File(args[1]);

        // The desktop window makes this call when it opens; a headless run does not make it at
        // all, and then LibreOffice and readpst count as absent: Office files get no PDF image
        // and mailboxes are not unpacked.
        String problems = OsUtil.systemCheck();
        if (!problems.isEmpty()) {
            System.err.println("System check reported: " + problems);
            System.exit(2);
        }

        // KNOWN DIFFERENCE FROM THE PRODUCT. readpst as the engine starts it is not repeatable: it
        // runs several jobs at once and returns a different set of files on each run of the same
        // mailbox, and it writes a random number into every message. No recorded output could
        // match that. The test points the engine at a wrapper that runs one job and fixes the
        // number (GoldenOutputTest.writeReadpstWrapper). The engine itself is unchanged.
        String readpstWrapper = System.getProperty("golden.readpst");
        if (readpstWrapper != null) {
            Field location = OsUtil.class.getDeclaredField("readPstExecutableLocation");
            location.setAccessible(true);
            location.set(null, readpstWrapper);
        }

        // Stand in for the search index and the review application, so that the run needs
        // neither, and so that what the engine sends to the index can be compared as well.
        HttpServer stub = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        stub.createContext("/", exchange -> record(exchange, captureFile));
        stub.start();
        String stubUrl = "http://localhost:" + stub.getAddress().getPort();
        Settings.getSettings().setProperty(ParameterProcessing.SOLR_ENDPOINT, stubUrl);
        Settings.getSettings().setProperty(ParameterProcessing.REVIEW_ENDPOINT, stubUrl + "/review");

        FreeEedMain.main(new String[]{"-param_file", projectFile.getPath()});

        stub.stop(0);
        // The engine leaves non-daemon threads behind, so the JVM would not end by itself.
        System.exit(0);
    }

    private static synchronized void record(HttpExchange exchange, File captureFile) throws IOException {
        byte[] body = readAll(exchange.getRequestBody());
        String entry = exchange.getRequestMethod() + " " + exchange.getRequestURI() + "\n"
                + new String(body, StandardCharsets.UTF_8) + "\n";
        Files.write(captureFile.toPath(), entry.getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        byte[] reply = "OK".getBytes(StandardCharsets.UTF_8);
        // A single Solr server has no cluster state to report. Answering this one request with
        // "not found" keeps the engine on the path it takes with the Solr the product ships.
        int status = exchange.getRequestURI().getPath().startsWith("/solr/zookeeper") ? 404 : 200;
        exchange.sendResponseHeaders(status, reply.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(reply);
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int n;
        while ((n = in.read(chunk)) != -1) {
            buffer.write(chunk, 0, n);
        }
        return buffer.toByteArray();
    }
}
