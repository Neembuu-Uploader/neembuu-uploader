package neembuu.uploader.uploaders;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how Filebin builds its URLs and reads the JSON answer of
 * POST https://filebin.net/{bin}/{filename}.
 */
public class FilebinTest {

    /**
     * The real answer (HTTP 201) to an upload of neembuu-uploader-test.txt.
     */
    private static final String UPLOAD_RESPONSE = "{\n"
            + "    \"bin\": {\n"
            + "        \"id\": \"vxbp1wu6vll0z370\",\n"
            + "        \"readonly\": false,\n"
            + "        \"bytes\": 0,\n"
            + "        \"bytes_readable\": \"0 B\",\n"
            + "        \"files\": 0,\n"
            + "        \"updated_at\": \"2026-12-21T14:21:17.100515Z\",\n"
            + "        \"updated_at_relative\": \"now\",\n"
            + "        \"created_at\": \"2026-12-21T14:21:15.501379Z\",\n"
            + "        \"created_at_relative\": \"now\",\n"
            + "        \"expired_at\": \"2026-12-27T14:21:17.100515Z\",\n"
            + "        \"expired_at_relative\": \"5 days from now\"\n"
            + "    },\n"
            + "    \"file\": {\n"
            + "        \"filename\": \"neembuu-uploader-test.txt\",\n"
            + "        \"content-type\": \"text/plain; charset=utf-8\",\n"
            + "        \"bytes\": 72,\n"
            + "        \"bytes_readable\": \"72 B\",\n"
            + "        \"md5\": \"8kPACO+MOUVV9I+Fs6S8Yw==\",\n"
            + "        \"sha1\": \"4a180a7355ee13b9ca698c52c7ebd233cef7999d\",\n"
            + "        \"sha256\": \"ea69fe16ffb5f7dabcc1c3c1af50e8eacee2303d3a9f0a0c6077f94cdd5ccf59\",\n"
            + "        \"updated_at\": \"2026-12-21T14:21:16.648443Z\",\n"
            + "        \"updated_at_relative\": \"now\",\n"
            + "        \"created_at\": \"2026-12-21T14:21:16.648443Z\",\n"
            + "        \"created_at_relative\": \"now\"\n"
            + "    }\n"
            + "}";

    @Test
    public void testParseUploadResponse() throws Exception {
        Filebin.UploadResult result = Filebin.parseUploadResponse(201, UPLOAD_RESPONSE);
        assertEquals("https://filebin.net/vxbp1wu6vll0z370", result.binUrl);
        assertEquals("https://filebin.net/vxbp1wu6vll0z370/neembuu-uploader-test.txt", result.fileUrl);
        assertEquals("2026-12-27T14:21:17.100515Z", result.expiresAt);
    }

    /**
     * The file URL uses the name filebin answers with, which may differ from
     * the name sent.
     */
    @Test
    public void testParseUploadResponseUsesStoredFileName() throws Exception {
        Filebin.UploadResult result = Filebin.parseUploadResponse(201,
                "{\"bin\":{\"id\":\"mybin1234567890a\"},\"file\":{\"filename\":\"my photo.jpg\"}}");
        assertEquals("https://filebin.net/mybin1234567890a", result.binUrl);
        assertEquals("https://filebin.net/mybin1234567890a/my%20photo.jpg", result.fileUrl);
        assertEquals("", result.expiresAt);
    }

    /**
     * Errors are plain text with a 4xx or 5xx status, as documented at
     * https://filebin.net/api (these bodies are the documented examples).
     */
    @Test
    public void testParseUploadResponseFailsOnErrorStatus() {
        assertUploadFails(405, "This bin is locked and can not be written to", "HTTP 405");
        assertUploadFails(507, "Storage limit reached. Please retry later.", "Storage limit reached");
        assertUploadFails(403, "Forbidden", "Forbidden");
        assertUploadFails(500, "", "HTTP 500");
        assertUploadFails(502, null, "HTTP 502");
    }

    /**
     * A JSON body is only trusted with HTTP 201.
     */
    @Test
    public void testParseUploadResponseFailsOnOkJsonWithWrongStatus() {
        assertUploadFails(200, UPLOAD_RESPONSE, "HTTP 200");
    }

    @Test
    public void testParseUploadResponseFailsOnNonJson() {
        assertUploadFails(201, "<html><body>502 Bad Gateway</body></html>", "Unexpected");
    }

    @Test
    public void testParseUploadResponseFailsWithoutBinOrFile() {
        assertUploadFails(201, "{}", "No bin or file name");
        assertUploadFails(201, "{\"bin\":{\"id\":\"abc\"}}", "No bin or file name");
        assertUploadFails(201, "{\"file\":{\"filename\":\"a.txt\"}}", "No bin or file name");
        assertUploadFails(201, "{\"bin\":{\"id\":\"\"},\"file\":{\"filename\":\"a.txt\"}}", "No bin or file name");
    }

    @Test
    public void testFileUrl() {
        assertEquals("https://filebin.net/vxbp1wu6vll0z370/neembuu-uploader-test.txt",
                Filebin.fileUrl("vxbp1wu6vll0z370", "neembuu-uploader-test.txt"));
    }

    @Test
    public void testBinUrl() {
        assertEquals("https://filebin.net/vxbp1wu6vll0z370", Filebin.binUrl("vxbp1wu6vll0z370"));
    }

    @Test
    public void testEncodePathSegment() {
        assertEquals("neembuu-uploader_test.v1~.txt", Filebin.encodePathSegment("neembuu-uploader_test.v1~.txt"));
        assertEquals("my%20file%2B1.txt", Filebin.encodePathSegment("my file+1.txt"));
        assertEquals("a%23b%3Fc%25d%26e.txt", Filebin.encodePathSegment("a#b?c%d&e.txt"));
        assertEquals("caf%C3%A9.txt", Filebin.encodePathSegment("caf\u00e9.txt"));
        assertEquals("%E6%97%A5%E6%9C%AC.png", Filebin.encodePathSegment("\u65e5\u672c.png"));
    }

    @Test
    public void testNewBinId() {
        Random random = new Random(42);
        for (int i = 0; i < 100; i++) {
            String bin = Filebin.newBinId(random);
            assertEquals(Filebin.BIN_ID_LENGTH, bin.length());
            assertTrue(bin, bin.matches("[a-z0-9]+"));
        }
        assertFalse(Filebin.newBinId(random).equals(Filebin.newBinId(random)));
    }

    private static void assertUploadFails(int statusCode, String response, String expectedMessagePart) {
        try {
            Filebin.parseUploadResponse(statusCode, response);
            fail("Expected the upload to fail for HTTP " + statusCode + ": " + response);
        } catch (Exception e) {
            assertTrue(e.getMessage(), e.getMessage().contains(expectedMessagePart));
        }
    }
}
