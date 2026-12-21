package neembuu.uploader.uploaders;

import neembuu.uploader.accounts.KrakenfilesAccount;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how Krakenfiles reads the answers of
 * https://krakenfiles.com/api/server/available, of the upload server and of
 * the token check of the account.
 */
public class KrakenfilesTest {

    /**
     * Real answer of /api/server/available.
     */
    @Test
    public void testParseUploadServer() throws Exception {
        String[] server = Krakenfiles.parseUploadServer("{\"status\":200,\"data\":{\"url\":\"https:\\/\\/hs6.krakencloud.net\\/api\\/file\",\"serverAccessToken\":\"OGQxN2UxZmM0NzVmMmMyYk3VKgJb-vB-G_fhPHGli4To16rk7XBt12JZvGC8yFfM\"}}");
        assertEquals("https://hs6.krakencloud.net/api/file", server[0]);
        assertEquals("OGQxN2UxZmM0NzVmMmMyYk3VKgJb-vB-G_fhPHGli4To16rk7XBt12JZvGC8yFfM", server[1]);
    }

    /**
     * Example of https://krakenfiles.com/developers/api/upload.
     */
    @Test
    public void testParseUploadServerFromDocs() throws Exception {
        String[] server = Krakenfiles.parseUploadServer("{\"status\":200,\"data\":{\"url\":\"https:\\/\\/ups123.krakenfiles.com\\/uploader\\/api\\/file\",\"serverAccessToken\":\"UDUGhqdPSzTb0gHLtc\"}}");
        assertEquals("https://ups123.krakenfiles.com/uploader/api/file", server[0]);
        assertEquals("UDUGhqdPSzTb0gHLtc", server[1]);
    }

    @Test
    public void testParseUploadServerFailsWhenNoServerIsAvailable() {
        try {
            Krakenfiles.parseUploadServer("{\"status\":500,\"data\":{\"message\":\"No available servers to upload file. Try again later\"}}");
            fail("Expected an exception");
        } catch (Exception e) {
            assertTrue(e.getMessage(), e.getMessage().contains("No available servers"));
        }
    }

    @Test
    public void testParseUploadServerFailsOnOtherHost() {
        try {
            Krakenfiles.parseUploadServer("{\"status\":200,\"data\":{\"url\":\"https:\\/\\/example.com\\/api\\/file\",\"serverAccessToken\":\"abc\"}}");
            fail("Expected an exception");
        } catch (Exception e) {
            assertTrue(e.getMessage(), e.getMessage().contains("example.com"));
        }
    }

    @Test
    public void testParseUploadServerFailsWithoutToken() {
        try {
            Krakenfiles.parseUploadServer("{\"status\":200,\"data\":{\"url\":\"https:\\/\\/hs6.krakencloud.net\\/api\\/file\"}}");
            fail("Expected an exception");
        } catch (Exception e) {
            assertTrue(e.getMessage(), e.getMessage().contains("No upload server"));
        }
    }

    @Test
    public void testParseUploadServerFailsOnHtml() {
        try {
            Krakenfiles.parseUploadServer("<html><body>502 Bad Gateway</body></html>");
            fail("Expected an exception");
        } catch (Exception e) {
            assertTrue(e.getMessage(), e.getMessage().contains("Unexpected"));
        }
    }

    @Test
    public void testIsUploadServerUrl() {
        assertTrue(Krakenfiles.isUploadServerUrl("https://hs6.krakencloud.net/api/file"));
        assertTrue(Krakenfiles.isUploadServerUrl("https://ups123.krakenfiles.com/uploader/api/file"));
        assertFalse(Krakenfiles.isUploadServerUrl("http://hs6.krakencloud.net/api/file"));
        assertFalse(Krakenfiles.isUploadServerUrl("https://krakencloud.net.example.com/api/file"));
        assertFalse(Krakenfiles.isUploadServerUrl("https://evilkrakencloud.net/api/file"));
        assertFalse(Krakenfiles.isUploadServerUrl("not a url"));
        assertFalse(Krakenfiles.isUploadServerUrl(""));
    }

    /**
     * Example of https://krakenfiles.com/developers/api/upload.
     */
    @Test
    public void testParseDownloadLink() throws Exception {
        assertEquals("https://krakenfiles.com/view/45A55526de/file.html",
                Krakenfiles.parseDownloadLink("{\"status\":200,\"data\":{\"url\":\"https:\\/\\/krakenfiles.com\\/view\\/45A55526de\\/file.html\",\"hash\":\"45A55526de\",\"title\":\"file.zip\",\"size\":234372034,\"folderId\":\"s#&dV@#Ia2b5cRh\",\"embedUrl\":\"https:\\/\\/krakenfiles.com\\/embed-video\\/asj34jkas\"}}"));
    }

    @Test
    public void testParseDownloadLinkFailsOnErrorStatus() {
        try {
            Krakenfiles.parseDownloadLink("{\"status\":500,\"data\":{\"message\":\"serverAccessToken has already been used\"}}");
            fail("Expected an exception");
        } catch (Exception e) {
            assertTrue(e.getMessage(), e.getMessage().contains("serverAccessToken has already been used"));
        }
    }

    /**
     * Real answer of the API to a rejected X-AUTH-TOKEN (HTTP 401).
     */
    @Test
    public void testParseDownloadLinkFailsOnAuthenticationError() {
        try {
            Krakenfiles.parseDownloadLink("{\"message\":\"Invalid credentials.\"}");
            fail("Expected an exception");
        } catch (Exception e) {
            assertTrue(e.getMessage(), e.getMessage().contains("Invalid credentials."));
        }
    }

    @Test
    public void testParseDownloadLinkFailsWithoutFilePage() {
        try {
            Krakenfiles.parseDownloadLink("{\"status\":200,\"data\":{\"hash\":\"45A55526de\"}}");
            fail("Expected an exception");
        } catch (Exception e) {
            assertTrue(e.getMessage(), e.getMessage().contains("No file page"));
        }
    }

    @Test
    public void testParseDownloadLinkFailsOnEmptyResponse() {
        try {
            Krakenfiles.parseDownloadLink("");
            fail("Expected an exception");
        } catch (Exception e) {
            assertTrue(e.getMessage(), e.getMessage().contains("Krakenfiles.com"));
        }
    }

    @Test
    public void testMaxFileSize() {
        assertEquals(1024L * 1024 * 1024, Krakenfiles.MAX_FILE_SIZE);
        assertEquals(5L * 1024 * 1024 * 1024, Krakenfiles.MAX_FILE_SIZE_ACCOUNT);
    }

    /**
     * Example of https://krakenfiles.com/developers/api/file-manager.
     */
    @Test
    public void testIsTokenAccepted() {
        assertTrue(KrakenfilesAccount.isTokenAccepted("{\"status\":200,\"perPage\":1,\"page\":1,\"totalItems\":0,\"totalPages\":0,\"data\":[]}"));
    }

    /**
     * Real answers of GET /api/file to a wrong and to a missing token (HTTP 401).
     */
    @Test
    public void testIsTokenAcceptedRejectsErrors() {
        assertFalse(KrakenfilesAccount.isTokenAccepted("{\"message\":\"Invalid credentials.\"}"));
        assertFalse(KrakenfilesAccount.isTokenAccepted("{\"message\":\"Missing X-AUTH-TOKEN\"}"));
        assertFalse(KrakenfilesAccount.isTokenAccepted("<html></html>"));
        assertFalse(KrakenfilesAccount.isTokenAccepted(""));
        assertFalse(KrakenfilesAccount.isTokenAccepted(null));
    }
}
