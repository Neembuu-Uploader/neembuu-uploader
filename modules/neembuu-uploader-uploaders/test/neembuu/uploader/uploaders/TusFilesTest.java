package neembuu.uploader.uploaders;

import java.util.List;
import org.apache.http.NameValuePair;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how TusFiles (Send.now) reads the upload page and the answer of the
 * upload script of a file server.
 */
public class TusFilesTest {

    /**
     * Trimmed from https://send.now/upload (December 2026): the upload form
     * (whose attributes are not always separated by spaces), then other forms
     * of the page.
     */
    private static final String UPLOAD_PAGE =
            "<html><body>"
            + "<form autocomplete=\"off\" id=\"uploadfile\" method=\"POST\" enctype=\"multipart/form-data\""
            + " action=\"https://d5223.send.now/cgi-bin/upload.cgi?upload_type=file&amp;utype=anon\">"
            + "<input type=\"hidden\" name=\"sess_id\" value=\"\">"
            + "<input type=\"hidden\" name=\"utype\" value=\"anon\">"
            + "<input autocomplete=\"false\" name=\"hidden\" type=\"text\" style=\"display:none;\">"
            + "<input type=\"file\" multiple=\"multiple\" id=\"file_0\" class=\"d-none\">"
            + "<input type=\"checkbox\" name=\"enableemail\" id=\"enableemail\">"
            + "<input type=\"email\" class=\"form-control\" name=\"link_rcpt\" id=\"link_rcpt\">"
            + "<input type=\"password\" class=\"form-control \"name=\"link_pass\" placeholder=\"Password (optional)\">"
            + "<input type=\"number\" class=\"form-control\" style=\"width:40px\"name=\"file_expire_time\" placeholder=\" 15\">"
            + "<select class=\"form-control\"name=\"file_expire_unit\" style=\"width:68px\" required>"
            + "<option value=\"MINUTE\">Minutes</option><option value=\"DAY\" selected>Days</option></select>"
            + "<input type=\"number\" class=\"form-control\" style=\"width:40px\" name=\"file_max_dl\"placeholder=\"0\">"
            + "<input type=\"checkbox\" class=\"chunk-input\" id=\"chunked_upload\" role=\"switch\" checked>"
            + "</form>"
            + "<form class=\"on-form\" autocomplete=\"off\" novalidate><input type=\"text\" id=\"officenew_name\"></form>"
            + "</body></html>";

    /** The Cloudflare challenge page served instead of a page of the site. */
    private static final String CHALLENGE_PAGE =
            "<!DOCTYPE html><html lang=\"en-US\"><head><title>Just a moment...</title></head>"
            + "<body><noscript>Enable JavaScript and cookies to continue</noscript></body></html>";

    @Test
    public void testFindUploadForm() {
        Document doc = Jsoup.parse(UPLOAD_PAGE, TusFiles.UPLOAD_PAGE_URL);
        Element form = TusFiles.findUploadForm(doc);
        assertNotNull(form);
        assertEquals("https://d5223.send.now/cgi-bin/upload.cgi?upload_type=file&utype=anon", form.attr("abs:action"));
    }

    @Test
    public void testFindUploadFormReturnsNullOnChallengePage() {
        assertNull(TusFiles.findUploadForm(Jsoup.parse(CHALLENGE_PAGE, TusFiles.UPLOAD_PAGE_URL)));
    }

    @Test
    public void testFormFields() {
        Element form = TusFiles.findUploadForm(Jsoup.parse(UPLOAD_PAGE, TusFiles.UPLOAD_PAGE_URL));
        List<NameValuePair> fields = TusFiles.formFields(form);
        String[][] expected = {
            {"sess_id", ""}, {"utype", "anon"}, {"hidden", ""}, {"enableemail", ""}, {"link_rcpt", ""},
            {"link_pass", ""}, {"file_expire_time", ""}, {"file_expire_unit", "DAY"}, {"file_max_dl", ""}
        };
        assertEquals(expected.length, fields.size());
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i][0], fields.get(i).getName());
            assertEquals(expected[i][0], expected[i][1], fields.get(i).getValue());
        }
    }

    /** The upload script answers progress lines, then the result as JSON on the last line. */
    @Test
    public void testParseFileCode() throws Exception {
        assertEquals("ab12cd34ef56", TusFiles.parseFileCode(
                "\n\n[{\"file_code\":\"ab12cd34ef56\",\"file_status\":\"OK\"}]\n"));
        assertEquals("https://send.now/ab12cd34ef56", TusFiles.downloadLink("ab12cd34ef56"));
    }

    @Test
    public void testParseFileCodeRefusedFile() {
        try {
            TusFiles.parseFileCode("[{\"file_code\":\"movie.exe\",\"file_status\":\"not allowed extension\"}]");
            fail("A refused file must fail");
        } catch (Exception ex) {
            assertTrue(ex.getMessage(), ex.getMessage().contains("not allowed extension"));
        }
    }

    @Test(expected = Exception.class)
    public void testParseFileCodeUnexpectedAnswer() throws Exception {
        TusFiles.parseFileCode("<html><body>Internal Server Error</body></html>");
    }

    @Test(expected = Exception.class)
    public void testParseFileCodeNoFile() throws Exception {
        TusFiles.parseFileCode("[]");
    }
}
