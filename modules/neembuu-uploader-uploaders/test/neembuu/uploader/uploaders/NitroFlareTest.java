package neembuu.uploader.uploaders;

import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how NitroFlare reads the upload page and the upload answer.
 * <p>
 * The pages below need a logged-in account, so the fixtures follow what the
 * plugin expects (a jQuery File Upload script on plugins/fileupload/index.php
 * and its JSON answer); the live behaviour is not confirmed.
 */
public class NitroFlareTest {

    private static final String HOMEPAGE =
            "<html><body><div id=\"upload\">"
            + "<iframe src=\"plugins/fileupload/index.php?lang=en\" frameborder=\"0\"></iframe>"
            + "</div></body></html>";

    private static final String UPLOAD_PAGE =
            "<html><head><script>"
            + "$('#fileupload').fileupload({\n"
            + "    url: \"https://s95.nitroflare.com:8443/index.php\",\n"
            + "    formData: { user: 'a1b2c3d4e5' },\n"
            + "    maxFileSize: 10737418240\n"
            + "});\n"
            + "var links = '';\n"
            + "var other = { url: \"https://example.com/not-this-one\", user: 'not-this-one' };"
            + "</script></head><body></body></html>";

    private static final String UPLOAD_RESPONSE =
            "{\"files\":[{\"name\":\"test.txt\",\"size\":4,\"type\":\"text\\/plain\","
            + "\"url\":\"https:\\/\\/nitroflare.com\\/view\\/ABC123DEF\\/test.txt\"}]}";

    @Test
    public void testFindFileUploadPageUrl() {
        assertEquals("http://www.nitroflare.com/plugins/fileupload/index.php?lang=en",
                NitroFlare.findFileUploadPageUrl(HOMEPAGE));
    }

    @Test(expected = RuntimeException.class)
    public void testFindFileUploadPageUrlFailsWhenLinkMissing() {
        NitroFlare.findFileUploadPageUrl("<html><body><a href=\"login\">Login</a></body></html>");
    }

    @Test
    public void testParseUploadUser() {
        assertEquals("a1b2c3d4e5", NitroFlare.parseUploadUser(UPLOAD_PAGE));
    }

    @Test
    public void testParseUploadServerUrl() {
        assertEquals("https://s95.nitroflare.com:8443/index.php", NitroFlare.parseUploadServerUrl(UPLOAD_PAGE));
    }

    @Test(expected = RuntimeException.class)
    public void testParseUploadServerUrlFailsWhenScriptMissing() {
        NitroFlare.parseUploadServerUrl("<html><body>Please log in</body></html>");
    }

    @Test
    public void testParseDownloadLinkUnescapesSlashes() {
        assertEquals("https://nitroflare.com/view/ABC123DEF/test.txt", NitroFlare.parseDownloadLink(UPLOAD_RESPONSE));
    }

    @Test(expected = RuntimeException.class)
    public void testParseDownloadLinkFailsWithoutUrl() {
        NitroFlare.parseDownloadLink("{\"files\":[{\"name\":\"test.txt\",\"error\":\"File is too big\"}]}");
    }
}
