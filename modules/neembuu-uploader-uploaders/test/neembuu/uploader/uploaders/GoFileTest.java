package neembuu.uploader.uploaders;

import neembuu.uploader.accounts.GoFileAccount;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how GoFile reads the download page from the upload response and how
 * GoFileAccount checks the API token, with responses from https://gofile.io/api.
 */
public class GoFileTest {

    /**
     * The example response of POST https://upload.gofile.io/uploadfile.
     */
    private static final String UPLOAD_OK =
            "{\"status\":\"ok\",\"data\":{"
            + "\"id\":\"d4c5e6f7-a8b9-4c0d-9e1f-2a3b4c5d6e7f\",\"type\":\"file\",\"name\":\"report.pdf\","
            + "\"parentFolder\":\"9f8e7d6c-5b4a-3928-1716-151413121110\",\"parentFolderCode\":\"x7k2p9Qm\","
            + "\"downloadPage\":\"https://gofile.io/d/x7k2p9Qm\",\"code\":\"Qp9w8eR7\",\"size\":2481621,"
            + "\"md5\":\"0f8adc1149b1a2c3d4e5f60718293a4b\",\"mimetype\":\"application/pdf\","
            + "\"createTime\":1754512800,\"modTime\":1754512800,\"servers\":[\"store-1\"]}}";

    @Test
    public void testParseDownloadPage() throws Exception {
        assertEquals("https://gofile.io/d/x7k2p9Qm", GoFile.parseDownloadPage(UPLOAD_OK));
    }

    /**
     * Free accounts are capped: Gofile answers error-limits with an explanation in data.
     */
    @Test
    public void testParseDownloadPageFailsOnErrorStatusWithExplanation() {
        try {
            GoFile.parseDownloadPage("{\"status\":\"error-limits\",\"data\":\"Content count limit reached\"}");
            fail("An error status must fail the upload");
        } catch (Exception e) {
            assertTrue(e.getMessage(), e.getMessage().contains("error-limits: Content count limit reached"));
        }
    }

    /**
     * The real answer to a rejected token: {"status":"error-token","data":{}}.
     */
    @Test
    public void testParseDownloadPageFailsOnErrorStatus() {
        try {
            GoFile.parseDownloadPage("{\"status\":\"error-token\",\"data\":{}}");
            fail("An error status must fail the upload");
        } catch (Exception e) {
            assertTrue(e.getMessage(), e.getMessage().contains("(error-token)"));
        }
    }

    @Test
    public void testParseDownloadPageFailsOnHtml() {
        try {
            GoFile.parseDownloadPage("<html><body>502 Bad Gateway</body></html>");
            fail("A non-JSON response must fail the upload");
        } catch (Exception e) {
            assertTrue(e.getMessage(), e.getMessage().contains("502 Bad Gateway"));
        }
    }

    @Test
    public void testParseDownloadPageFailsWithoutDownloadPage() {
        try {
            GoFile.parseDownloadPage("{\"status\":\"ok\",\"data\":{\"id\":\"d4c5e6f7\"}}");
            fail("A response without download page must fail the upload");
        } catch (Exception e) {
            assertTrue(e.getMessage(), e.getMessage().startsWith("No download page"));
        }
    }

    /**
     * The example response of GET https://api.gofile.io/accounts/getid.
     */
    @Test
    public void testParseAccountId() {
        assertEquals("8b9c0d1e-2f3a-4b4c-ad5e-6f7a8b9c0d1e", GoFileAccount.parseAccountId(
                "{\"status\":\"ok\",\"data\":{\"id\":\"8b9c0d1e-2f3a-4b4c-ad5e-6f7a8b9c0d1e\","
                + "\"email\":\"jane@example.com\",\"tier\":\"premium\"}}"));
    }

    /**
     * The real answer of /accounts/getid without a valid token (HTTP 401).
     */
    @Test
    public void testParseAccountIdReturnsNullOnRejectedToken() {
        assertNull(GoFileAccount.parseAccountId("{\"status\":\"error-token\",\"data\":{}}"));
    }

    @Test
    public void testParseAccountIdReturnsNullOnInvalidResponse() {
        assertNull(GoFileAccount.parseAccountId(""));
    }
}
