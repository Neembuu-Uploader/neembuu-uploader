package neembuu.uploader.uploaders;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how FileJoker reads the upload form and the upload result.
 * The upload form is only shown to logged-in users, so its fixture is built
 * from what the plugin expects; the login page is trimmed from the live site
 * (December 2026).
 */
public class FileJokerTest {

    private static final String UPLOAD_PAGE =
            "<html><body>"
            + "<form action=\"/\" method=\"get\"><input name=\"op\" value=\"search\"></form>"
            + "<form id=\"ff_file\" action=\"https://fs01.filejoker.net/upload/2\" method=\"post\""
            + " enctype=\"multipart/form-data\">"
            + "<input type=\"hidden\" name=\"upload_type\" value=\"file\">"
            + "<input type=\"hidden\" name=\"sess_id\" value=\"sess123\">"
            + "<input type=\"hidden\" name=\"srv_tmp_url\" value=\"https://fs01.filejoker.net/tmp\">"
            + "<input type=\"hidden\" name=\"srv_id\" value=\"2\">"
            + "<input type=\"file\" name=\"file_1\">"
            + "</form>"
            + "</body></html>";

    /**
     * What anonymous visitors get: every page redirects to the login form.
     */
    private static final String LOGIN_PAGE =
            "<html><body>"
            + "<form action=\"/login\" method=\"post\" name=\"FL\" data-type=\"login\">"
            + "<input type=\"email\" name=\"email\" value=\"\" id=\"inputEmail\">"
            + "<input type=\"password\" name=\"password\" id=\"inputPassword\">"
            + "<div class=\"form-group captcha\"></div>"
            + "<input type=\"hidden\" name=\"op\" value=\"login\">"
            + "<input type=\"hidden\" name=\"redirect\" value=\"\">"
            + "<input type=\"hidden\" name=\"rand\" value=\"\">"
            + "</form>"
            + "</body></html>";

    private static final String UPLOAD_RESPONSE =
            "<html><body><form method=\"post\">"
            + "<input type=\"hidden\" name=\"fn\" value=\"abc123def456\">"
            + "<input type=\"hidden\" name=\"st\" value=\"OK\">"
            + "</form></body></html>";

    private static final String UPLOAD_RESULT =
            "<html><body><table>"
            + "<tr><td>File name:</td><td>file.zip</td></tr>"
            + "<tr><td>Size:</td><td>1 MB</td></tr>"
            + "<tr><td>Download link:</td><td><a href=\"https://filejoker.net/abc123def456\">https://filejoker.net/abc123def456</a></td></tr>"
            + "</table></body></html>";

    @Test
    public void testFindUploadForm() {
        Element form = FileJoker.findUploadForm(Jsoup.parse(UPLOAD_PAGE));
        assertNotNull(form);
        assertEquals("https://fs01.filejoker.net/upload/2", form.attr("action"));
        assertEquals("sess123", form.select("input[name=sess_id]").attr("value"));
        assertEquals("https://fs01.filejoker.net/tmp", form.select("input[name=srv_tmp_url]").attr("value"));
        assertEquals("2", form.select("input[name=srv_id]").attr("value"));
    }

    @Test
    public void testFindUploadFormReturnsNullOnLoginPage() {
        assertNull(FileJoker.findUploadForm(Jsoup.parse(LOGIN_PAGE)));
    }

    @Test
    public void testBuildUploadUrl() {
        assertEquals("https://fs01.filejoker.net/upload/2/?X-Progress-ID=8426262479780",
                FileJoker.buildUploadUrl("https://fs01.filejoker.net/upload/2", "8426262479780"));
    }

    @Test
    public void testFindUploadedFileCode() {
        assertEquals("abc123def456", FileJoker.findUploadedFileCode(Jsoup.parse(UPLOAD_RESPONSE)));
    }

    @Test
    public void testFindUploadedFileCodeReturnsEmptyWhenMissing() {
        assertEquals("", FileJoker.findUploadedFileCode(Jsoup.parse(LOGIN_PAGE)));
    }

    @Test
    public void testFindDownloadLink() {
        Document doc = Jsoup.parse(UPLOAD_RESULT);
        assertEquals("https://filejoker.net/abc123def456", FileJoker.findDownloadLink(doc));
    }

    @Test
    public void testFindDownloadLinkReturnsNullWithoutTable() {
        assertNull(FileJoker.findDownloadLink(Jsoup.parse(LOGIN_PAGE)));
    }
}
