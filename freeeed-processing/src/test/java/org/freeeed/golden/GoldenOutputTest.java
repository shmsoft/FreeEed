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

import org.apache.commons.io.FileUtils;
import org.freeeed.util.OsUtil;
import org.junit.AfterClass;
import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Processes a small fixed corpus from start to finish and compares what comes out with a
 * recorded copy. It fails when the output changes, whatever the reason.
 *
 * What is compared, and how, is described in src/test/resources/golden/README.md. Read it
 * before recording a new expected output: a changed output is a finding to explain, not a
 * file to refresh.
 *
 * The test needs a Tika server, LibreOffice, tesseract and readpst. On a machine without
 * them it is skipped with a message that names what is missing; it does not fail.
 */
public class GoldenOutputTest {

    /** Set -Dgolden.update=true to record the output of this run as the expected output. */
    private static final boolean UPDATE = Boolean.getBoolean("golden.update");

    private static final String TIKA_URL = "http://localhost:9998/version";
    /** Bytes are carried through String operations unchanged with this charset. */
    private static final Charset BYTES = StandardCharsets.ISO_8859_1;

    private static final File BASE_DIR = new File(System.getProperty("basedir", ".")).getAbsoluteFile();
    private static final File GOLDEN_DIR = new File(BASE_DIR, "src/test/resources/golden");
    private static final File WORK_DIR = new File(BASE_DIR, "target/golden");

    private static Process tikaStartedHere;

    @BeforeClass
    public static void requireTools() throws Exception {
        Assume.assumeTrue("Golden output test skipped: it runs on Linux or macOS only.", OsUtil.isNix());

        String missing = OsUtil.systemCheck();
        Assume.assumeTrue("Golden output test skipped: " + missing.trim(), missing.isEmpty());
        Assume.assumeTrue("Golden output test skipped: tesseract is not on the PATH.", isOnPath("tesseract"));
        Assume.assumeTrue("Golden output test skipped: perl is not on the PATH.", isOnPath("perl"));

        if (!isTikaUp()) {
            File tikaJar = findTikaJar();
            Assume.assumeTrue("Golden output test skipped: no Tika server answers on port 9998 and no "
                    + "tika-server.jar was found to start one. Start Tika (./start_dev_services.sh), or "
                    + "set -Dgolden.tika.jar=/path/to/tika-server.jar.", tikaJar != null);
            tikaStartedHere = startTika(tikaJar);
            Assume.assumeTrue("Golden output test skipped: the Tika server from " + tikaJar
                    + " did not answer on port 9998 within two minutes.", tikaStartedHere != null);
        }
    }

    @AfterClass
    public static void stopTika() {
        if (tikaStartedHere != null) {
            // The server runs its parser in a child process: stop that as well.
            tikaStartedHere.descendants().forEach(ProcessHandle::destroy);
            tikaStartedHere.destroy();
        }
    }

    @Test
    public void stagedInput() throws Exception {
        runAndCompare("staged", false);
    }

    @Test
    public void stageInPlace() throws Exception {
        runAndCompare("in-place", true);
    }

    private void runAndCompare(String mode, boolean stageInPlace) throws Exception {
        File runDir = new File(WORK_DIR, mode);
        FileUtils.deleteDirectory(runDir);
        File cwd = new File(runDir, "cwd");
        File home = new File(runDir, "home");
        File tmp = new File(runDir, "tmp");
        File corpus = new File(runDir, "corpus");
        File capture = new File(runDir, "index-requests.raw");
        for (File dir : new File[]{cwd, home, tmp}) {
            assertTrue(dir.mkdirs());
        }
        FileUtils.copyDirectory(new File(BASE_DIR, "config"), new File(cwd, "config"));
        FileUtils.copyDirectory(new File(GOLDEN_DIR, "corpus"), corpus);

        String project = new String(Files.readAllBytes(new File(GOLDEN_DIR, "project.template").toPath()),
                StandardCharsets.UTF_8)
                .replace("${INPUT}", corpus.getPath())
                .replace("${STAGE_IN_PLACE}", Boolean.toString(stageInPlace));
        Files.write(new File(cwd, "golden.project").toPath(), project.getBytes(StandardCharsets.UTF_8));

        runEngine(cwd, home, tmp, capture, new File(runDir, "engine.log"));

        File results = new File(home, "FreeEed-output/freeeed-output/golden/output/results");
        Map<String, byte[]> actual = collectOutput(runDir, results, capture);

        File actualDir = new File(runDir, "actual");
        write(actualDir, actual);
        File expectedDir = new File(GOLDEN_DIR, "expected/" + mode);
        if (UPDATE) {
            FileUtils.deleteDirectory(expectedDir);
            write(expectedDir, actual);
            System.out.println("Golden output RECORDED, not compared: " + expectedDir);
            return;
        }
        compare(expectedDir, actualDir, actual);
    }

    // ------------------------------------------------------------------ running the engine

    private void runEngine(File cwd, File home, File tmp, File capture, File log) throws Exception {
        String classPath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        List<String> command = new ArrayList<>();
        command.add(new File(System.getProperty("java.home"), "bin/java").getPath());
        command.add("-Xmx1024m");
        // Everything the engine writes outside its output directory goes under these two.
        command.add("-Duser.home=" + home.getPath());
        command.add("-Djava.io.tmpdir=" + tmp.getPath());
        // The engine writes text with the platform charset; fix it so the output does not
        // depend on the locale of the machine that runs the test.
        command.add("-Dfile.encoding=UTF-8");
        command.add("-Dgolden.readpst=" + writeReadpstWrapper(cwd).getPath());
        command.add("-cp");
        command.add(classPath);
        command.add(GoldenRunLauncher.class.getName());
        command.add("golden.project");
        command.add(capture.getPath());

        Process process = new ProcessBuilder(command)
                .directory(cwd)
                .redirectErrorStream(true)
                .redirectOutput(log)
                .start();
        if (!process.waitFor(30, TimeUnit.MINUTES)) {
            process.destroyForcibly();
            fail("The processing run did not finish in 30 minutes. Log: " + log);
        }
        assertEquals("The processing run failed. Log: " + log, 0, process.exitValue());
    }

    /**
     * readpst as the engine starts it is not repeatable, in two ways. This wrapper removes both;
     * see the note in {@link GoldenRunLauncher}.
     *
     * 1. It runs several jobs at once, and the same mailbox then comes out as a different set of
     *    files on each run. The wrapper adds "-j 0": one job.
     * 2. It writes a random number into the MIME boundary of every message, so the bytes, the
     *    size and the hash of a message differ from run to run. The wrapper replaces the number
     *    with a fixed one in the files readpst wrote.
     */
    private File writeReadpstWrapper(File dir) throws IOException {
        File wrapper = new File(dir, "readpst-repeatable");
        String script = "#!/bin/sh\n"
                + OsUtil.getReadPstExecutableLocation() + " -j 0 \"$@\" || exit $?\n"
                + "out=\"\"; previous=\"\"\n"
                + "for arg in \"$@\"; do [ \"$previous\" = \"-o\" ] && out=\"$arg\"; previous=\"$arg\"; done\n"
                + "[ -n \"$out\" ] && find \"$out\" -type f -exec perl -pi -e "
                + "'s/(boundary-LibPST-iamunique-)\\d+/${1}1000000000/g' {} +\n"
                + "exit 0\n";
        Files.write(wrapper.toPath(), script.getBytes(StandardCharsets.UTF_8));
        assertTrue(wrapper.setExecutable(true));
        return wrapper;
    }

    // ------------------------------------------------------------------ reading the output

    /**
     * Turns the output of a run into the files that are compared. Each is one view of the output;
     * the names are the file names under expected/.
     */
    private Map<String, byte[]> collectOutput(File runDir, File results, File capture) throws IOException {
        Map<String, byte[]> views = new LinkedHashMap<>();

        File loadFile = new File(results, "metadata1.csv");
        File zip = new File(results, "native1.zip");
        assertTrue("No load file was written: " + loadFile, loadFile.isFile());
        assertTrue("No output zip was written: " + zip, zip.isFile());

        views.put("load-file.csv", normalise(Files.readAllBytes(loadFile.toPath()), runDir));

        // The output zip: every entry in the order it was written, with its size, and the
        // extracted text of every document in full.
        StringBuilder listing = new StringBuilder();
        ByteArrayOutputStream texts = new ByteArrayOutputStream();
        try (ZipFile zipFile = new ZipFile(zip)) {
            Enumeration<? extends ZipEntry> entries = zipFile.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                byte[] content;
                try (InputStream in = zipFile.getInputStream(entry)) {
                    content = in.readAllBytes();
                }
                if (entry.getName().startsWith("images/")) {
                    // NOT COMPARED BY SIZE. A PDF image is rendered by LibreOffice or by a PDF
                    // library, and both write the time of rendering into it; its length also
                    // changes with the LibreOffice version and the fonts installed. The test
                    // checks that the image is there, in its place, and is a PDF.
                    listing.append(entry.getName()).append('\t').append(isPdf(content) ? "PDF" : "NOT A PDF").append('\n');
                } else {
                    listing.append(entry.getName()).append('\t').append(content.length).append('\n');
                }
                if (entry.getName().startsWith("text/")) {
                    texts.write(("===== " + entry.getName() + " =====\n").getBytes(StandardCharsets.UTF_8));
                    texts.write(content);
                    texts.write('\n');
                }
            }
        }
        views.put("zip-listing.txt", listing.toString().getBytes(StandardCharsets.UTF_8));
        views.put("extracted-text.txt", texts.toByteArray());

        // The HTML previews, written next to the results.
        File previewDir = new File(results, "html_output");
        ByteArrayOutputStream previews = new ByteArrayOutputStream();
        if (previewDir.isDirectory()) {
            List<Path> files;
            try (Stream<Path> walk = Files.walk(previewDir.toPath())) {
                files = walk.filter(Files::isRegularFile).collect(Collectors.toList());
            }
            for (String file : new TreeSet<>(files.stream().map(Path::toString).collect(Collectors.toList()))) {
                String name = file.substring(previewDir.getPath().length() + 1);
                previews.write(("===== " + name + " =====\n").getBytes(StandardCharsets.UTF_8));
                previews.write(Files.readAllBytes(new File(file).toPath()));
                previews.write('\n');
            }
        }
        views.put("previews.txt", normalise(previews.toByteArray(), runDir));

        // What the engine sent to the search index and to the review application.
        byte[] requests = capture.isFile() ? Files.readAllBytes(capture.toPath()) : new byte[0];
        views.put("index-requests.txt", normalise(requests, runDir));
        return views;
    }

    /**
     * Replaces the two things in the output that cannot be the same on two runs. Nothing else
     * is altered: every other byte is compared as written.
     *
     * 1. The directory of this run. The engine records absolute paths in a few places (the
     *    source path of a message taken from an mbox file, the text of a preview error, the
     *    full path sent to the index). All of them start with the run directory.
     * 2. The random numbers Java puts in the names of temporary files and directories, which
     *    appear inside those same paths.
     */
    static byte[] normalise(byte[] content, File runDir) throws IOException {
        String run = runDir.getPath();
        String text = new String(content, BYTES);
        text = text.replace(run, "<RUN>");
        text = text.replace(URLEncoder.encode(run, "UTF-8"), "<RUN>");
        text = text.replaceAll("freeeed[0-9]+temp", "freeeed<N>temp");
        text = text.replaceAll("<RUN>/tmp/[0-9]+/", "<RUN>/tmp/<N>/");
        return text.getBytes(BYTES);
    }

    private static boolean isPdf(byte[] content) {
        return content.length > 5 && new String(content, 0, 5, BYTES).equals("%PDF-");
    }

    // ------------------------------------------------------------------ comparing

    private void compare(File expectedDir, File actualDir, Map<String, byte[]> actual) throws IOException {
        assertTrue("No expected output is recorded in " + expectedDir
                + ". See src/test/resources/golden/README.md.", expectedDir.isDirectory());
        List<String> differences = new ArrayList<>();
        TreeSet<String> names = new TreeSet<>(actual.keySet());
        String[] recorded = expectedDir.list();
        if (recorded != null) {
            for (String name : recorded) {
                if (!name.equals("ENVIRONMENT.txt")) {
                    names.add(name);
                }
            }
        }
        for (String name : names) {
            File expectedFile = new File(expectedDir, name);
            if (!actual.containsKey(name)) {
                differences.add(name + ": recorded, but this run did not produce it");
            } else if (!expectedFile.isFile()) {
                differences.add(name + ": produced by this run, but not recorded");
            } else {
                String difference = firstDifference(Files.readAllBytes(expectedFile.toPath()), actual.get(name));
                if (difference != null) {
                    differences.add(name + ": " + difference);
                }
            }
        }
        if (!differences.isEmpty()) {
            File environment = new File(expectedDir, "ENVIRONMENT.txt");
            fail("The processing output differs from the recorded output.\n  "
                    + String.join("\n  ", differences)
                    + "\nCompare:  diff -r " + expectedDir + " " + actualDir
                    + "\nTools at recording:\n" + (environment.isFile()
                            ? new String(Files.readAllBytes(environment.toPath()), StandardCharsets.UTF_8) : "  (not recorded)\n")
                    + "Tools now:\n" + describeEnvironment());
        }
    }

    private static String firstDifference(byte[] expected, byte[] actual) {
        String[] expectedLines = new String(expected, BYTES).split("\n", -1);
        String[] actualLines = new String(actual, BYTES).split("\n", -1);
        int common = Math.min(expectedLines.length, actualLines.length);
        for (int i = 0; i < common; i++) {
            if (!expectedLines[i].equals(actualLines[i])) {
                return "first difference at line " + (i + 1)
                        + "\n      expected: " + shorten(expectedLines[i])
                        + "\n      actual:   " + shorten(actualLines[i]);
            }
        }
        if (expectedLines.length != actualLines.length) {
            return "expected " + expectedLines.length + " lines, got " + actualLines.length;
        }
        return null;
    }

    private static String shorten(String line) {
        return line.length() <= 300 ? line : line.substring(0, 300) + " ...";
    }

    private void write(File dir, Map<String, byte[]> views) throws IOException {
        if (!dir.isDirectory()) {
            assertTrue(dir.mkdirs());
        }
        for (Map.Entry<String, byte[]> view : views.entrySet()) {
            Files.write(new File(dir, view.getKey()).toPath(), view.getValue());
        }
        Files.write(new File(dir, "ENVIRONMENT.txt").toPath(), describeEnvironment().getBytes(StandardCharsets.UTF_8));
    }

    // ------------------------------------------------------------------ tools

    /** The versions of the tools whose output ends up in the recorded files. */
    private static String describeEnvironment() {
        return "  Tika server: " + httpGet(TIKA_URL) + "\n"
                + "  LibreOffice: " + firstLine(OsUtil.getSOfficeExecutableLocation(), "--version") + "\n"
                + "  tesseract:   " + firstLine("tesseract", "--version") + "\n"
                + "  readpst:     " + firstLine(OsUtil.getReadPstExecutableLocation(), "-V") + "\n";
    }

    private static String firstLine(String... command) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            process.waitFor(30, TimeUnit.SECONDS);
            return output.isEmpty() ? "(no output)" : output.split("\n")[0].trim();
        } catch (Exception e) {
            return "(not available: " + e.getMessage() + ")";
        }
    }

    private static boolean isOnPath(String executable) {
        String path = System.getenv("PATH");
        if (path == null) {
            return false;
        }
        for (String dir : path.split(File.pathSeparator)) {
            if (new File(dir, executable).canExecute()) {
                return true;
            }
        }
        return false;
    }

    private static boolean isTikaUp() {
        return httpGet(TIKA_URL) != null;
    }

    private static String httpGet(String url) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(2000);
            connection.setReadTimeout(5000);
            if (connection.getResponseCode() != 200) {
                return null;
            }
            try (InputStream in = connection.getInputStream()) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
            }
        } catch (IOException e) {
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /**
     * Looks for the Tika server the product ships: where -Dgolden.tika.jar says, then in a
     * complete pack next to the repository, then in an installed copy.
     */
    private static File findTikaJar() {
        List<File> candidates = new ArrayList<>();
        String configured = System.getProperty("golden.tika.jar");
        if (configured != null && !configured.isEmpty()) {
            candidates.add(new File(configured));
        }
        File besideRepo = BASE_DIR.getParentFile().getParentFile();
        candidates.add(new File(besideRepo, "freeeed_complete_pack/freeeed-tika/tika-server.jar"));
        candidates.add(new File(besideRepo, "freeeed-tika/tika-server.jar"));
        candidates.add(new File(System.getProperty("user.home"), ".local/share/FreeEed/freeeed-tika/tika-server.jar"));
        for (File candidate : candidates) {
            if (candidate.isFile()) {
                return candidate;
            }
        }
        return null;
    }

    private static Process startTika(File tikaJar) throws Exception {
        File dir = new File(WORK_DIR, "tika");
        FileUtils.forceMkdir(dir);
        Process process = new ProcessBuilder(
                new File(System.getProperty("java.home"), "bin/java").getPath(), "-Xmx1024m", "-jar", tikaJar.getPath())
                .directory(dir)
                .redirectErrorStream(true)
                .redirectOutput(new File(dir, "tika.log"))
                .start();
        for (int second = 0; second < 120; second++) {
            if (isTikaUp()) {
                return process;
            }
            if (!process.isAlive()) {
                return null;
            }
            Thread.sleep(1000);
        }
        process.descendants().forEach(ProcessHandle::destroy);
        process.destroy();
        return null;
    }
}
