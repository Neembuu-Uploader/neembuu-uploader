package neembuu.uploader.uploaders;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how ClicknUpload reads the upload form and the upload result.
 * The upload form is only shown to logged-in users, so its fixture is built
 * from what the plugin expects; the login page is trimmed from the live site
 * clicknupload.click (December 2026).
 */
public class ClicknUploadTest {

    private static final String UPLOAD_PAGE =
            "<html><body>"
            + "<form method=\"POST\" action=\"https://clicknupload.click/\" name=\"FL\">"
            + "<input type=\"hidden\" name=\"op\" value=\"login\">"
            + "</form>"
            + "<form name=\"file\" enctype=\"multipart/form-data\""
            + " action=\"https://srv1.clicknupload.click/cgi-bin/upload.cgi?upload_id=\" method=\"post\">"
            + "<input type=\"hidden\" name=\"upload_type\" value=\"file\">"
            + "<input type=\"hidden\" name=\"sess_id\" value=\"sess123\">"
            + "<input type=\"hidden\" name=\"srv_tmp_url\" value=\"https://srv1.clicknupload.click/tmp\">"
            + "<input type=\"file\" name=\"file_0\">"
            + "</form>"
            + "</body></html>";

    /**
     * What anonymous visitors get: every page redirects to ?op=login.
     */
    private static final String LOGIN_PAGE =
            "<html><body>"
            + "<form method=\"POST\" action=\"https://clicknupload.click/\" name=\"FL\">"
            + "<input type=\"hidden\" name=\"op\" value=\"login\">"
            + "<input type=\"hidden\" name=\"token\" value=\"t0k3n\">"
            + "<input type=\"hidden\" name=\"rand\" value=\"\">"
            + "<input type=\"hidden\" name=\"redirect\" value=\"\">"
            + "<input type=\"text\" name=\"login\" value=\"\">"
            + "<input type=\"password\" name=\"password\">"
            + "</form>"
            + "</body></html>";

    private static final String UPLOAD_RESPONSE =
            "<html><body><form name=\"F1\" method=\"POST\">"
            + "<textarea name=\"op\">upload_result</textarea>"
            + "<textarea name=\"fn\">abc123def456</textarea>"
            + "<textarea name=\"st\">OK</textarea>"
            + "</form></body></html>";

    private static final String UPLOAD_RESULT =
            "<html><body>"
            + "<textarea>https://clicknupload.click/abc123def456</textarea>"
            + "<textarea>[URL=https://clicknupload.click/abc123def456]file.zip[/URL]</textarea>"
            + "<textarea>&lt;a href=\"https://clicknupload.click/abc123def456\"&gt;file.zip&lt;/a&gt;</textarea>"
            + "<textarea>https://clicknupload.click/abc123def456?killcode=k1</textarea>"
            + "</body></html>";

    @Test
    public void testFindUploadForm() {
        Element form = ClicknUpload.findUploadForm(Jsoup.parse(UPLOAD_PAGE));
        assertNotNull(form);
        assertEquals("https://srv1.clicknupload.click/cgi-bin/upload.cgi?upload_id=", form.attr("action"));
        assertEquals("sess123", form.select("input[name=sess_id]").attr("value"));
        assertEquals("https://srv1.clicknupload.click/tmp", form.select("input[name=srv_tmp_url]").attr("value"));
    }

    @Test
    public void testFindUploadFormReturnsNullOnLoginPage() {
        assertNull(ClicknUpload.findUploadForm(Jsoup.parse(LOGIN_PAGE)));
    }

    @Test
    public void testBuildUploadUrl() {
        assertEquals("https://srv1.clicknupload.click/cgi-bin/upload.cgi?upload_id=123&js_on=1&utype=reg&upload_type=file",
                ClicknUpload.buildUploadUrl("https://srv1.clicknupload.click/cgi-bin/upload.cgi?upload_id=", "123", "reg"));
    }

    @Test
    public void testFindUploadedFileCode() {
        assertEquals("abc123def456", ClicknUpload.findUploadedFileCode(Jsoup.parse(UPLOAD_RESPONSE)));
    }

    @Test
    public void testFindUploadedFileCodeReturnsEmptyWhenMissing() {
        assertEquals("", ClicknUpload.findUploadedFileCode(Jsoup.parse(LOGIN_PAGE)));
    }

    @Test
    public void testFindLinks() {
        Document doc = Jsoup.parse(UPLOAD_RESULT);
        assertEquals("https://clicknupload.click/abc123def456", ClicknUpload.findDownloadLink(doc));
        assertEquals("https://clicknupload.click/abc123def456?killcode=k1", ClicknUpload.findDeleteLink(doc));
    }

    @Test
    public void testFindLinksWhenMissing() {
        Document doc = Jsoup.parse(LOGIN_PAGE);
        assertNull(ClicknUpload.findDownloadLink(doc));
        assertEquals("", ClicknUpload.findDeleteLink(doc));
    }
}
