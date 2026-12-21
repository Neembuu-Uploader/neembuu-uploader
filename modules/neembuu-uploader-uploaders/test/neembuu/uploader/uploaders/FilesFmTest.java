package neembuu.uploader.uploaders;

import neembuu.uploader.accounts.FilesFmAccount;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how Files.fm checks files before uploading, reads the JSON answers of
 * api/get_upload_id.php and api/file/upload, and builds its links. The
 * responses are real answers of https://api.files.fm.
 */
public class FilesFmTest {

    /**
     * Real answer of get_upload_id.php?access_type=LINK without an account.
     */
    private static final String FOLDER_RESPONSE =
            "{\"hash\":\"64fjrm8jgb4d8m86\",\"delete_key\":\"0a499b2a879d9ecb4f0d501fb59a22cc\","
            + "\"add_key\":\"7edd3239ec8f81db665fee07b069b5b7\",\"UserID\":\"null\","
            + "\"FolderName\":\"2026-12-21_64fjrm8jgb4d8m86\",\"UploadID\":\"298761676\"}";

    @Test
    public void testParseFolder() throws Exception {
        FilesFm.Folder folder = FilesFm.parseFolder(FOLDER_RESPONSE);
        assertEquals("64fjrm8jgb4d8m86", folder.hash);
        assertEquals("7edd3239ec8f81db665fee07b069b5b7", folder.addKey);
        assertEquals("0a499b2a879d9ecb4f0d501fb59a22cc", folder.deleteKey);
    }

    @Test
    public void testParseFolderWithoutDeleteKey() throws Exception {
        FilesFm.Folder folder = FilesFm.parseFolder(
                "{\"hash\":\"64fjrm8jgb4d8m86\",\"add_key\":\"7edd3239ec8f81db665fee07b069b5b7\"}");
        assertEquals("64fjrm8jgb4d8m86", folder.hash);
        assertNull(folder.deleteKey);
    }

    @Test(expected = Exception.class)
    public void testParseFolderFailsWithoutAddKey() throws Exception {
        FilesFm.parseFolder("{\"hash\":\"64fjrm8jgb4d8m86\",\"delete_key\":\"0a499b2a879d9ecb4f0d501fb59a22cc\"}");
    }

    @Test(expected = Exception.class)
    public void testParseFolderFailsOnHtml() throws Exception {
        FilesFm.parseFolder("<html><body>502 Bad Gateway</body></html>");
    }

    @Test(expected = Exception.class)
    public void testParseFolderFailsOnUnsafeHash() throws Exception {
        FilesFm.parseFolder("{\"hash\":\"../x?y\",\"add_key\":\"7edd3239ec8f81db665fee07b069b5b7\"}");
    }

    /**
     * Real answer of api/file/upload with the folder add key, as the plugin
     * got it for its live test upload.
     */
    @Test
    public void testParseFileHash() throws Exception {
        assertEquals("cmr9v7bbf7r3hara", FilesFm.parseFileHash("{\n"
                + "    \"file_hash\": \"cmr9v7bbf7r3hara\",\n"
                + "    \"file_delete_key\": \"\",\n"
                + "    \"file_name\": \"neembuu-uploader-test.txt\",\n"
                + "    \"timestamp_uploaded\": 1797868115,\n"
                + "    \"timestamp_last_modified\": 1797868115\n"
                + "}"));
    }

    /**
     * Real answer of api/file/upload to a request without a file: a file
     * hash, but no file name.
     */
    @Test(expected = Exception.class)
    public void testParseFileHashFailsWithoutFileName() throws Exception {
        FilesFm.parseFileHash("{\n"
                + "    \"file_hash\": \"2kckd587qvkd7na6\",\n"
                + "    \"file_delete_key\": \"\",\n"
                + "    \"file_name\": null,\n"
                + "    \"timestamp_uploaded\": 1797862811,\n"
                + "    \"timestamp_last_modified\": 1797862811\n"
                + "}");
    }

    /**
     * A wrong add key gets HTTP 405 with an empty body.
     */
    @Test(expected = Exception.class)
    public void testParseFileHashFailsOnEmptyBody() throws Exception {
        FilesFm.parseFileHash("");
    }

    @Test
    public void testUploadError() {
        assertNull(FilesFm.uploadError(200));
        assertNotNull(FilesFm.uploadError(405));
        assertEquals("file name has a double extension", FilesFm.uploadError(491));
        assertEquals("file size limit exceeded", FilesFm.uploadError(493));
        assertEquals("HTTP 502", FilesFm.uploadError(502));
    }

    @Test
    public void testLinks() {
        assertEquals("https://api.files.fm/api/get_upload_id.php?access_type=LINK", FilesFm.createFolderUrl());
        assertEquals("https://files.fm/u/64fjrm8jgb4d8m86", FilesFm.folderUrl("64fjrm8jgb4d8m86"));
        assertEquals("https://files.fm/f/cmr9v7bbf7r3hara", FilesFm.fileUrl("cmr9v7bbf7r3hara"));
        assertEquals("https://files.fm/u/64fjrm8jgb4d8m86?k=0a499b2a879d9ecb4f0d501fb59a22cc",
                FilesFm.editUrl("64fjrm8jgb4d8m86", "0a499b2a879d9ecb4f0d501fb59a22cc"));
    }

    @Test
    public void testIsAllowedFileName() {
        assertTrue(FilesFm.isAllowedFileName("notes.txt"));
        assertTrue(FilesFm.isAllowedFileName("archive.tar.gz"));
        assertTrue(FilesFm.isAllowedFileName("setup.exe"));
        assertTrue(FilesFm.isAllowedFileName("setup.v2.exe"));
        assertFalse(FilesFm.isAllowedFileName("invoice.pdf.exe"));
        assertFalse(FilesFm.isAllowedFileName("PHOTO.JPG.SCR"));
    }

    @Test
    public void testMaxFileSize() {
        assertEquals(5L * 1024 * 1024 * 1024, FilesFm.MAX_FILE_SIZE);
    }

    @Test
    public void testBasicAuthorization() {
        assertEquals("Basic ZGVtbzpkZW1v", FilesFmAccount.basicAuthorization("demo", "demo"));
    }

    /**
     * Real answer of authenticate_user.php to wrong credentials.
     */
    @Test
    public void testLoginAnswers() {
        assertFalse(FilesFmAccount.isLoginAccepted(
                "{\n    \"Success\": false,\n    \"Message\": \"Login failed!\",\n    \"SessionID\": null\n}"));
        assertTrue(FilesFmAccount.isLoginAccepted("{\"Success\": true, \"Message\": null, \"SessionID\": \"abc\"}"));
        assertFalse(FilesFmAccount.isLoginAccepted("<html></html>"));
        assertTrue(FilesFmAccount.needsTwoFactor("{\"Success\": false, \"Status\": \"two_factor_auth_required\","
                + " \"Message\": \"Two-factor auth required\", \"TotpEnabled\": false}"));
        assertFalse(FilesFmAccount.needsTwoFactor("{\"Success\": false, \"Message\": \"Login failed!\"}"));
    }
}
