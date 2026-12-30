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
package org.freeeed.print;

import org.freeeed.util.OsUtil;
import org.junit.Assume;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class OfficePrintCommandTest {

    @Test
    public void everyPathIsOneArgument() {
        List<String> command = OfficePrint.sofficeCommand(
                "/usr/bin/soffice", "/data/All documents/a b.xls", "/data/All documents", "/data/All documents/.soffice_profile");
        assertEquals(Arrays.asList(
                "/usr/bin/soffice",
                "--headless",
                "-env:UserInstallation=file:///data/All%20documents/.soffice_profile",
                "--convert-to",
                "pdf:writer_pdf_Export",
                "/data/All documents/a b.xls",
                "--outdir",
                "/data/All documents"), command);
    }

    @Test
    public void windowsPathsStayWhole() {
        List<String> command = OfficePrint.sofficeCommand(
                "C:\\Program Files\\LibreOffice\\program\\soffice.exe",
                "C:\\Users\\Records Officer\\in\\memo.doc",
                "C:\\Users\\Records Officer\\in",
                "C:\\Users\\Records Officer\\in\\.soffice_profile");
        assertEquals(8, command.size());
        assertEquals("C:\\Program Files\\LibreOffice\\program\\soffice.exe", command.get(0));
        assertEquals("-env:UserInstallation=file:///C:/Users/Records%20Officer/in/.soffice_profile", command.get(2));
        assertEquals("C:\\Users\\Records Officer\\in\\memo.doc", command.get(5));
        assertEquals("C:\\Users\\Records Officer\\in", command.get(7));
    }

    @Test
    public void fileUrlOfAUnixPath() {
        assertEquals("file:///home/user/out/.soffice_profile", OfficePrint.fileUrl("/home/user/out/.soffice_profile"));
        assertEquals("file:///home/a%20b/out", OfficePrint.fileUrl("/home/a b/out"));
    }

    @Test
    public void fileUrlOfAWindowsPath() {
        assertEquals("file:///C:/Users/mark/out", OfficePrint.fileUrl("C:\\Users\\mark\\out"));
        assertEquals("file:///C:/Users/First%20Last/out", OfficePrint.fileUrl("C:\\Users\\First Last\\out"));
    }

    /** The real thing, where LibreOffice is installed: a file in a folder with a space in its name. */
    @Test
    public void convertsAFileInAFolderWithASpace() throws Exception {
        OsUtil.systemCheck();
        Assume.assumeTrue("LibreOffice is not installed", OsUtil.hasSOffice());
        File dir = new File(Files.createTempDirectory("office print").toFile(), "All documents");
        assertTrue(dir.mkdirs());
        File input = new File(dir, "a note.txt");
        Files.write(input.toPath(), "A note.\n".getBytes("UTF-8"));
        File output = new File(dir, "a note.txt.pdf");

        assertTrue(OfficePrint.getInstance().convertToPdfWithSOffice(input, output));

        byte[] head = Arrays.copyOf(Files.readAllBytes(output.toPath()), 4);
        assertEquals("%PDF", new String(head, "US-ASCII"));
    }
}
