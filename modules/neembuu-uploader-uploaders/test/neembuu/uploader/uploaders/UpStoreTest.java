package neembuu.uploader.uploaders;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how UpStore finds the upload URL on the UpStore.net homepage and
 * reads the download link from the upload response.
 */
public class UpStoreTest {

    /**
     * Trimmed from the live homepage (December 2026): a Dropzone upload form,
     * then the login form.
     */
    private static final String HOMEPAGE =
            "<html><body>"
            + "<div id=\"dropzone\">"
            + "<form action=\"https://d121.upstore.net/newupload/\" class=\"dropzone\" id=\"fileloader\""
            + " enctype=\"multipart/form-data\" method=\"post\">"
            + "<input name=\"file\" type=\"file\" multiple hidden />"
            + "</form>"
            + "</div>"
            + "<form action=\"/account/login/\" method=\"post\" autocomplete=\"off\">"
            + "<input type=\"hidden\" name=\"url\" value=\"https%3A%2F%2Fupstore.net%2F\">"
            + "<input type=\"text\" name=\"email\" class=\"text\" placeholder=\"E-mail\" value=\"\">"
            + "<input type=\"password\" name=\"password\" class=\"text\" placeholder=\"Password\" value=\"\">"
            + "<input type=\"submit\" class=\"submit\" name=\"send\" value=\"Login\">"
            + "</form>"
            + "</body></html>";

    /**
     * A page without the upload form, e.g. an error page.
     */
    private static final String PAGE_WITHOUT_UPLOAD_FORM =
            "<html><body>"
            + "<form action=\"/account/login/\" method=\"post\">"
            + "<input type=\"text\" name=\"email\">"
            + "</form>"
            + "</body></html>";

    @Test
    public void testFindUploadUrlOnCurrentHomepage() {
        Document doc = Jsoup.parse(HOMEPAGE);
        assertEquals("https://d121.upstore.net/newupload/", UpStore.findUploadUrl(doc));
    }

    @Test
    public void testFindUploadUrlReturnsEmptyWhenMissing() {
        Document doc = Jsoup.parse(PAGE_WITHOUT_UPLOAD_FORM);
        assertEquals("", UpStore.findUploadUrl(doc));
    }

    @Test
    public void testParseDownloadLink() {
        assertEquals("https://upstore.net/AbC12x",
                UpStore.parseDownloadLink("{\"hash\":\"AbC12x\",\"uname\":\"file.zip\"}"));
    }

    @Test
    public void testParseDownloadLinkWithSpaces() {
        assertEquals("https://upstore.net/AbC12x",
                UpStore.parseDownloadLink("{ \"uname\": \"file.zip\", \"hash\": \"AbC12x\" }"));
    }

    /**
     * The upload server answers with an error code instead of a hash,
     * e.g. when uploads are disabled for free users.
     */
    @Test
    public void testParseDownloadLinkReturnsNullOnError() {
        assertNull(UpStore.parseDownloadLink("{\"error\":\"error (disable)\"}"));
    }

    @Test
    public void testParseDownloadLinkReturnsNullOnEmptyResponse() {
        assertNull(UpStore.parseDownloadLink(""));
    }
}
