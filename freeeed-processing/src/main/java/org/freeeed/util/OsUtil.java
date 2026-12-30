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
package org.freeeed.util;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import org.apache.commons.io.IOUtils;
import org.apache.commons.lang.StringUtils;
import org.freeeed.api.tika.TikaRestApi;
import org.freeeed.services.Util;


import com.google.common.annotations.VisibleForTesting;
import org.freeeed.services.Settings;

public class OsUtil {

    private static final Logger LOGGER = LogFactory.getLogger(OsUtil.class.getName());
    private List<String> buffer = new ArrayList<>();
    // cached results of system check
    private static boolean hasReadpst;
    private static boolean hasSOffice;
    private static String readPstExecutableLocation;
    private static String sofficeExecutableLocation;

    private static final String READPST_VERSION = "ReadPST / LibPST v0.6.66";

    // For debugging Windows code flow
    private static boolean debuggingWindows = false;

    /**
     * @return the readpst
     */
    public static boolean hasReadpst() {
        return hasReadpst;
    }

    public static boolean hasSOffice() {
        return hasSOffice;
    }

    public static enum OS {
        LINUX, WINDOWS, MACOSX, UNKNOWN
    };

    /**
     * Determine the underlying OS.
     *
     * @return OS on which we are running
     */
    static public OS getOs() {
        if (debuggingWindows) return OS.WINDOWS;
        String platform = System.getProperty("os.name").toLowerCase();
        if (platform.startsWith("windows")) {
            return OS.WINDOWS;
        } else if (platform.startsWith("linux")) {
            return OS.LINUX;
        } else if (platform.startsWith("mac os x")) {
            return OS.MACOSX;
        } else {
            return OS.UNKNOWN;
        }
    }

    /**
     * Determine if we are running on Unix (Linux or Mac OS).
     *
     * @return true if running on *nix, false if not.
     */
    public static boolean isNix() {
        OS os = getOs();
        return (os == OS.LINUX || os == OS.MACOSX);
    }

    /**
     * Determine if we are running on Linux.
     *
     * @return true if running on Linix, false if not.
     */
    public static boolean isLinux() {
        return (getOs() == OS.LINUX);
    }

    /**
     * Determine if we are running on Mac OS.
     *
     * @return true if running on Mac, false if not.
     */
    public static boolean isMac() {
        return (getOs() == OS.MACOSX);
    }

    /**
     * Determine if we are running on Windows.
     *
     * @return true if running on Windows, false if not.
     */
    public static boolean isWindows() {
        OS os = getOs();
        return (os == OS.WINDOWS);
    }

    /**
     * Returns a stable OS identifier expected by external tools/scripts.
     *
     * Choices: "linux", "mac", "mac_intel", "win".
     */
    public static String whichOs() {
        OS os = getOs(); // Assuming you have this method
        switch (os) {
            case WINDOWS:
                return "win";
            case LINUX:
                return "linux";
            case MACOSX:
                String arch = System.getProperty("os.arch", "").toLowerCase();

                // 1. Check for native Apple Silicon (running on ARM JDK)
                if (arch.contains("aarch") || arch.contains("arm64") || arch.contains("arm")) {
                    return "mac";
                }

                // 2. Check for Rosetta (Intel JDK running on Apple Silicon)
                if (isRosetta()) {
                    return "mac";
                }

                // 3. Fallback to actual Intel Mac
                return "mac_intel";

            default:
                return "linux";
        }
    }

    /**
     * Checks if the process is running under Rosetta translation.
     * Returns true if sysctl.proc_translated is 1.
     */
    private static boolean isRosetta() {
        try {
            Process process = new ProcessBuilder("sysctl", "-in", "sysctl.proc_translated").start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line = reader.readLine();
                // If output is "1", we are running on Apple Silicon via Rosetta
                return "1".equals(line != null ? line.trim() : "");
            }
        } catch (Exception e) {
            // Ignore errors, assume not Rosetta
            return false;
        }
    }

    public static List<String> runCommand(String command, long timeout) throws IOException {
        return runCommand(command, false, timeout);
    }

    public static List<String> runCommand(String command) throws IOException {
        return runCommand(command, false, Settings.getSettings().getProcessTimeout());
    }

    public static List<String> runCommand(String command, boolean addErrorStream) throws IOException {
        return runCommand(command, addErrorStream, Settings.getSettings().getProcessTimeout());
    }

    public static List<String> runCommand(String command, boolean addErrorStream, long timeout) throws IOException {
        LOGGER.fine("Running command: " + command + " with addErrorStream = "  + addErrorStream + " and process timeout in sec " + timeout);
        Process p = Runtime.getRuntime().exec(command);
        return waitAndCollect(p, command, addErrorStream, timeout);
    }

    /**
     * Runs a command given as a list of arguments, one argument per element. Nothing is split on
     * spaces, so a path with a space in it, the path of the executable included, stays whole.
     * The timeout, and what happens when it passes, are those of {@link #runCommand(String)}.
     */
    public static List<String> runCommand(List<String> command) throws IOException {
        return runCommand(command, false, Settings.getSettings().getProcessTimeout());
    }

    public static List<String> runCommand(List<String> command, boolean addErrorStream, long timeout) throws IOException {
        LOGGER.fine("Running command: " + command + " with addErrorStream = "  + addErrorStream + " and process timeout in sec " + timeout);
        Process p = new ProcessBuilder(command).start();
        return waitAndCollect(p, command.toString(), addErrorStream, timeout);
    }

    private static List<String> waitAndCollect(Process p, String command, boolean addErrorStream, long timeout) throws IOException {
        List<String> output = new ArrayList<>();
        List<String> errorOutput = new ArrayList<>();
        try {
            if (!p.waitFor(timeout, TimeUnit.SECONDS)) {
                // Forcibly kill the whole process tree, not just the parent. Wrapper
                // launchers (e.g. the soffice script spawning soffice.bin) leave the
                // real worker orphaned and still running if we only destroy the parent.
                // descendants() is evaluated while the parent is still alive so the
                // child handles are captured before we kill it.
                p.descendants().forEach(ProcessHandle::destroyForcibly);
                p.destroyForcibly();
                p.waitFor(5, TimeUnit.SECONDS);
                throw new IOException("Process timed out after " + timeout + " seconds: " + command);
            }
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
        // read the output from the command
        output = IOUtils.readLines(p.getInputStream(), Charset.defaultCharset());
        errorOutput = IOUtils.readLines(p.getErrorStream(), Charset.defaultCharset());
        for (String line : errorOutput) {
            LOGGER.info(line);
        }
        if (addErrorStream) {
            output.addAll(errorOutput);
        }
        return output;
    }

    public static List<String> runUnixCommand(String[] command, boolean addErrorStream) {
        LOGGER.fine("Running command: " +  Arrays.toString(command));
        ArrayList<String> output = new ArrayList<>();
        try {
            String s;
            Process p = Runtime.getRuntime().exec(command);
            BufferedReader stdInput = new BufferedReader(new InputStreamReader(p.getInputStream()));
            BufferedReader stdError = new BufferedReader(new InputStreamReader(p.getErrorStream()));
            // read the output from the command            
            while ((s = stdInput.readLine()) != null) {
                output.add(s);
            }
            // read any errors from the attempted command
            while ((s = stdError.readLine()) != null) {
                if (addErrorStream) {
                    output.add(s);
                }

                LOGGER.fine(s);
            }
        } catch (IOException e) {
            LOGGER.warning("Could not run the following command: " + StringUtils.join(command));
        }
        return output;
    }

    public static String getReadPstExecutableLocation() {
        if (!hasReadpst()) {
            throw new RuntimeException("readpst is not available on this system");
        }
        return readPstExecutableLocation;
    }

    public static String getSOfficeExecutableLocation() {
        if (!hasSOffice()) {
            throw new RuntimeException("soffice is not available on this system");
        }
        return sofficeExecutableLocation;
    }

    @VisibleForTesting
    static String verifyReadpst() {
        hasReadpst = false;
        String errorMessage = "";
        if (isNix()) {
            hasReadpst = false;
            // attempt to detect where readpst is installed, even if it is not in PATH.
            String location = findExecutableLocation("readpst");
            if (verifyReadPst(location)) {
                hasReadpst = true;
                readPstExecutableLocation = location;
                LOGGER.info("Detected readpst at: " + readPstExecutableLocation);
            } else {
                LOGGER.severe("Utility not found " + READPST_VERSION);
                errorMessage = "Utility " + READPST_VERSION
                        + " is not found.\n"
                        + "It is needed to unpack *.pst mailboxes";
            }
        }
        return errorMessage;
    }


    private static String findExecutableLocation(String executableName) {
        return findExecutableLocation(executableName, new String[]{});
    }

    private static String findExecutableLocation(String executableName, String[] locations) {
        String[] standartLocations = {"", "/usr/bin/", "/bin/", "/usr/sbin/", "/sbin/", "/usr/local/bin/","/opt/homebrew/bin/"};
        List<String> allLocations = new ArrayList<String>();
        allLocations.addAll(Arrays.asList(standartLocations));
        allLocations.addAll(Arrays.asList(locations));
        for (String pathToExecutable : allLocations) {
            File file = new File(pathToExecutable, executableName);
            if (file.exists()) {
                return file.getAbsolutePath();
            }
        }
        return null;
    }

    static String verifySOffice() {
        String error = "";
        hasSOffice = false;
        if (isNix()) {
            try {
                String location = findExecutableLocation("soffice", new String[]{"/Applications/LibreOffice.app/Contents/MacOS"});
                if (!StringUtils.isEmpty(location)) {
                    List<String> output = OsUtil.runCommand(location + " --version");
                    if (!output.isEmpty()) {
                        String line = output.get(0);
                        if (line.startsWith("LibreOffice")) {
                            hasSOffice = true;
                            sofficeExecutableLocation = location;
                            LOGGER.info("Detected soffice at: " + sofficeExecutableLocation);
                            hasSOffice = true;
                        }
                    }
                }
            } catch (IOException e) {
                LOGGER.warning("Could not verify soffice");
            }
        } else if (isWindows()) {
            // Windows: LibreOffice is not on PATH by default, so probe the standard install
            // dirs. soffice.exe is a GUI launcher that does not reliably print --version to
            // stdout, so detect by presence of the executable rather than by parsing its output.
            String location = findExecutableLocation("soffice.exe", new String[]{
                    "C:\\Program Files\\LibreOffice\\program\\",
                    "C:\\Program Files (x86)\\LibreOffice\\program\\"});
            if (!StringUtils.isEmpty(location)) {
                hasSOffice = true;
                sofficeExecutableLocation = location;
                LOGGER.info("Detected soffice at: " + sofficeExecutableLocation);
            }
        }
        if (!hasSOffice) {
            error = "LibreOffice is not found.\n"
                    + "It is needed to convert office documents to PDF.\n"
                    + "Install LibreOffice from libreoffice.org to the default location,\n"
                    + "then restart FreeEed.";
        }
        return error;
    }

    private static boolean verifyReadPst(String readPstPath) {
        try {
            List<String> output = runCommand(readPstPath + " " + "-V");
            String versionMarker = "ReadPST / LibPST";
            String requiredVersion = READPST_VERSION;
            String error = "";
            for (String s : output) {
                if (s.startsWith(versionMarker)) {
                    if (s.compareTo(requiredVersion) < 0) {
                        error = "Required version of readpst: " + requiredVersion + " or higher";
                        LOGGER.info(error);
                    }
                    break;
                }
            }
            return error.isEmpty();
        } catch (IOException e) {
            LOGGER.warning("Unable to verify readpst at: " + readPstPath);
            return false;
        }
    }

    /**
     * Keep collecting output in buffer which can be queried from another thread
     *
     * @param command
     */
    public void runUnixCommandBuffered(String command) {
        LOGGER.fine("Running command: " + command);
        bufferInit();
        try {
            String s;
            Process p = Runtime.getRuntime().exec(command);
            BufferedReader stdInput = new BufferedReader(new InputStreamReader(p.getInputStream()));
            BufferedReader stdError = new BufferedReader(new InputStreamReader(p.getErrorStream()));
            // read the output from the command            
            while ((s = stdInput.readLine()) != null) {
                bufferAdd(s);
            }
            // read any errors from the attempted command
            while ((s = stdError.readLine()) != null) {
                bufferAdd("ERROR: " + s);
            }
        } catch (IOException e) {
            // important enough for now, re-think logging later
            System.err.println(e.getMessage());
            bufferAdd("Could not run the following command: " + command);
        }
    }

    synchronized private void bufferInit() {
        buffer = new ArrayList<>();
    }

    synchronized private void bufferAdd(String s) {
        buffer.add(s);
    }

    synchronized public String getLastOutputLine() {
        if (buffer.size() > 0) {
            return buffer.get(buffer.size() - 1);
        } else {
            return "";
        }
    }

    /**
     * Determine file type using the Unix "file" command.
     *
     * @param filePath file to determine the type.
     * @return first line of the output of the 'file' command. Consumers will
     * have to use 'startsWith() for comparisons.
     */
    public static String getFileType(String filePath) {
        String fileType = "Unknown";
        try {
            if (isNix()) {
                List<String> output = runCommand("file " + filePath);
                if (output.isEmpty()) {
                    return "Unknown";
                } else {
                    int column = output.get(0).indexOf(": ");
                    if (column < 0) {
                        return fileType;
                    }
                    return output.get(0).substring(column + 2);
                }
            } else {
                // TODO consider using a Windows-specific tool to find file type
                if ("pst".equals(Util.getExtension(filePath))) {
                    return "Microsoft Outlook";
                }
                return fileType;
            }
        } catch (IOException e) {
            LOGGER.severe("Could not verify file type");
        }
        return fileType;
    }

    public static String systemCheck() {
        StringBuilder errors = new StringBuilder();
        if (isNix()) {
            String error = verifyReadpst();
            if (!error.isEmpty()) {
                errors.append(error).append("\n\n");
            }
        }
        // LibreOffice is needed on every platform. readpst, above, is not: it is not how
        // Windows opens a PST, so reporting it missing there would be a false alarm.
        String error = verifySOffice();
        if (!error.isEmpty()) {
            errors.append(error);
        }
        return errors.toString();
    }

    public static List<String> getSystemSummary() {
        List<String> summary = new ArrayList<>();
        summary.add("readpst (PST extraction): " + hasReadpst);
        summary.add("soffice (LibreOffice command line interface): " + hasSOffice);
        return summary;
    }
    public static List<String> getServiceSummary() {
        List<String> summary = new ArrayList<>();
        TikaRestApi restApiTika = new TikaRestApi();
        try {
            String helloTika = restApiTika.helloTika();
            summary.add("Tika service: " + helloTika);
        } catch (Exception e) {
            summary.add("Tika service: not available");
        }
        return summary;
    }
    public static void runCommandDetached(String command) throws IOException {
        LOGGER.fine("Running detached command: " + command);

        ProcessBuilder pb;

        if (isWindows()) {
            // Windows-native launcher
            pb = new ProcessBuilder("cmd.exe", "/c", command);
        } else {
            // macOS / Linux
            pb = new ProcessBuilder("bash", "-c", command);
        }

        pb.redirectErrorStream(true);
        pb.start();
    }

    public static String findPython() {
        // 1. User-specified
        String configured = Settings.getSettings().getPythonExecutable();
        if (configured != null && !configured.isEmpty()) {
            File f = new File(configured);
            if (f.exists() && f.canExecute()) {
                return configured;
            }
            LOGGER.warning("Configured python executable not found: " + configured);
        }

        // 2. Linux / macOS
        if (isNix()) {

            // Common locations
            String home = System.getProperty("user.home");
            String[] unixPaths = {
                    home + "/.pyenv/shims/python",
                    home + "/.pyenv/shims/python3",
                    home + "/miniconda3/bin/python",
                    home + "/anaconda3/bin/python",
                    "/opt/homebrew/bin/python3",           // macOS ARM
                    "/usr/local/bin/python3",
                    "/usr/bin/python3"
            };

            for (String p : unixPaths) {
                if (new File(p).exists()) return p;
            }
        }

        // 3. Windows
        if (isWindows()) {
            if (commandExists("python.exe")) return "python.exe";
            if (commandExists("py.exe")) return "py.exe";

            String home = System.getProperty("user.home");

            String[] winPaths = {
                    "C:\\Python313\\python.exe",
                    "C:\\Python312\\python.exe",
                    "C:\\Python311\\python.exe",
                    "C:\\Python310\\python.exe",
                    home + "\\AppData\\Local\\Programs\\Python\\Python313\\python.exe",
                    home + "\\AppData\\Local\\Programs\\Python\\Python312\\python.exe",
                    home + "\\AppData\\Local\\Programs\\Python\\Python311\\python.exe",
                    home + "\\AppData\\Local\\Programs\\Python\\Python310\\python.exe"
            };

            for (String p : winPaths) {
                if (new File(p).exists()) return p;
            }
        }

        // Final fallback
        LOGGER.warning("No Python interpreter found. Falling back to 'python'.");
        return "python";
    }

    private static boolean commandExists(String command) {
        try {
            Process p = new ProcessBuilder(command, "--version").start();
            return p.waitFor(3, TimeUnit.SECONDS);
        } catch (Exception e) {
            return false;
        }
    }
    public static void main(String[] args) {
        System.out.println("Hello");
        String os = whichOs();
        System.out.println(os);
    }
}
