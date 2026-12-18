package neembuu.uploader.uploaders;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how NovaFile reads the upload form and the upload result.
 * The upload page is only shown to logged-in users, so its fixture is built
 * from what the plugin expects; the login page is trimmed from a Wayback
 * Machine capture of novafile.org/login (December 2026).
 */
public class NovaFileTest {

    private static final String UPLOAD_PAGE =
            "<html><body>"
            + "<form action=\"/\" method=\"get\"><input name=\"op\" value=\"search\"></form>"
            + "<form action=\"http://s07.novafile.com/upload/26\" method=\"post\" enctype=\"multipart/form-data\">"
            + "<input type=\"hidden\" name=\"upload_type\" value=\"file\">"
            + "<input type=\"hidden\" name=\"srv_id\" value=\"26\">"
            + "<input type=\"hidden\" name=\"sess_id\" value=\"sess123\">"
            + "<input type=\"hidden\" name=\"srv_tmp_url\" value=\"http://s07.novafile.com/tmp\">"
            + "<input type=\"file\" name=\"file_1\">"
            + "</form>"
            + "</body></html>";

    private static final String LOGIN_PAGE =
            "<html><body>"
            + "<form action=\"https://novafile.org/login\" method=\"post\" name=\"FL\">"
            + "<input type=\"text\" name=\"login\" value=\"\" placeholder=\"Username\">"
            + "<input type=\"password\" name=\"password\" placeholder=\"Password\">"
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
            + "<tr><td>Download link:</td><td><a href=\"https://novafile.org/abc123def456\">https://novafile.org/abc123def456</a></td></tr>"
            + "<tr><td>Forum code:</td><td><input value=\"[URL]...[/URL]\"></td></tr>"
            + "<tr><td>HTML code:</td><td><input value=\"&lt;a&gt;...&lt;/a&gt;\"></td></tr>"
            + "<tr><td>Direct link:</td><td><input value=\"\"></td></tr>"
            + "<tr><td>Delete link:</td><td><input value=\"https://novafile.org/abc123def456?killcode=k1\"></td></tr>"
            + "</table></body></html>";

    @Test
    public void testFindUploadForm() {
        Element form = NovaFile.findUploadForm(Jsoup.parse(UPLOAD_PAGE));
        assertNotNull(form);
        assertEquals("http://s07.novafile.com/upload/26", form.attr("action"));
        assertEquals("sess123", form.select("input[name=sess_id]").attr("value"));
        assertEquals("http://s07.novafile.com/tmp", form.select("input[name=srv_tmp_url]").attr("value"));
        assertEquals("26", form.select("input[name=srv_id]").attr("value"));
    }

    @Test
    public void testFindUploadFormReturnsNullOnLoginPage() {
        assertNull(NovaFile.findUploadForm(Jsoup.parse(LOGIN_PAGE)));
    }

    @Test
    public void testBuildUploadUrl() {
        assertEquals("http://s07.novafile.com/upload/26/?X-Progress-ID=6320548861194",
                NovaFile.buildUploadUrl("http://s07.novafile.com/upload/26", "6320548861194"));
    }

    @Test
    public void testFindUploadedFileCode() {
        assertEquals("abc123def456", NovaFile.findUploadedFileCode(Jsoup.parse(UPLOAD_RESPONSE)));
    }

    @Test
    public void testFindUploadedFileCodeReturnsEmptyWhenMissing() {
        assertEquals("", NovaFile.findUploadedFileCode(Jsoup.parse(LOGIN_PAGE)));
    }

    @Test
    public void testFindLinks() {
        Document doc = Jsoup.parse(UPLOAD_RESULT);
        assertEquals("https://novafile.org/abc123def456", NovaFile.findDownloadLink(doc));
        assertEquals("https://novafile.org/abc123def456?killcode=k1", NovaFile.findDeleteLink(doc));
    }

    @Test
    public void testFindLinksReturnNullWithoutTable() {
        Document doc = Jsoup.parse(LOGIN_PAGE);
        assertNull(NovaFile.findDownloadLink(doc));
        assertNull(NovaFile.findDeleteLink(doc));
    }
}
