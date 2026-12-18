package neembuu.uploader.uploaders;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how DepositFiles reads the upload API, the upload form and the
 * upload answer.
 */
public class DepositFilesTest {

    /**
     * Trimmed from https://dfiles.com/api/get_upload_info.php (progress id replaced).
     */
    private static final String UPLOAD_INFO =
            "<?xml version=\"1.0\" encoding=\"windows-1251\"?>\n"
            + "<result>\n"
            + "<max_file_size>10240</max_file_size>\n"
            + "<max_receivers>5</max_receivers>\n"
            + "<file_upload_check_dir>https://fileshare2111.dfiles.com/progress?X-Progress-ID=</file_upload_check_dir>\n"
            + "<http_upload_path>https://fileshare2111.dfiles.com/FS211-1u/?X-Progress-ID=0123456789abcdef</http_upload_path>\n"
            + "</result>";

    /**
     * The logged-in upload form, as the plugin expects it (not visible to
     * anonymous visitors, so not confirmed live).
     */
    private static final String HOMEPAGE_WITH_FORM =
            "<html><body>"
            + "<form id=\"login_frm\" action=\"\" method=\"post\"><input type=\"text\" name=\"login\"></form>"
            + "<form id=\"upload_form\" action=\"https://fileshare2111.dfiles.com/FS211-1u/\" method=\"post\" enctype=\"multipart/form-data\">"
            + "<input type=\"hidden\" name=\"MAX_FILE_SIZE\" value=\"10737418240\">"
            + "<input type=\"hidden\" name=\"UPLOAD_IDENTIFIER\" value=\"1700000000.abc\">"
            + "<input type=\"hidden\" name=\"go\" value=\"1\">"
            + "<input type=\"file\" name=\"files\">"
            + "</form></body></html>";

    /**
     * Trimmed from the https://dfiles.com/en/ homepage as an anonymous visitor.
     */
    private static final String HOMEPAGE_WITHOUT_FORM =
            "<html><body class=\"lang_en main_index page_files\">"
            + "<div class=\"login_block\" data-type=\"guest\"><a class=\"link\" href=\"/login.php?return=%2Fen%2F\">Sign In</a></div>"
            + "<p>All you need is to create an account and upload files.</p>"
            + "</body></html>";

    /**
     * The answer after the upload, as the plugin expects it.
     */
    private static final String UPLOAD_RESPONSE =
            "<html><body><script type=\"text/javascript\">"
            + "parent.ud_download_url = 'https://dfiles.com/files/abc123def';\n"
            + "parent.ud_delete_url = 'https://dfiles.com/rmv/abc123def/xyz789';\n"
            + "</script></body></html>";

    @Test
    public void testParseUploadPath() {
        assertEquals("https://fileshare2111.dfiles.com/FS211-1u/?X-Progress-ID=0123456789abcdef",
                DepositFiles.parseUploadPath(UPLOAD_INFO));
    }

    @Test
    public void testParseUploadPathIsEmptyWhenMissing() {
        assertEquals("", DepositFiles.parseUploadPath("<?xml version=\"1.0\"?><result><max_file_size>10240</max_file_size></result>"));
    }

    @Test
    public void testFindUploadForm() {
        Element form = DepositFiles.findUploadForm(Jsoup.parse(HOMEPAGE_WITH_FORM));
        assertNotNull(form);
        assertEquals("https://fileshare2111.dfiles.com/FS211-1u/", form.attr("action"));
        assertEquals("10737418240", form.select("input[name=MAX_FILE_SIZE]").attr("value"));
        assertEquals("1700000000.abc", form.select("input[name=UPLOAD_IDENTIFIER]").attr("value"));
        assertEquals("1", form.select("input[name=go]").attr("value"));
    }

    @Test
    public void testFindUploadFormReturnsNullWhenMissing() {
        assertNull(DepositFiles.findUploadForm(Jsoup.parse(HOMEPAGE_WITHOUT_FORM)));
    }

    @Test
    public void testParseLinks() {
        assertEquals("https://dfiles.com/files/abc123def", DepositFiles.parseDownloadLink(UPLOAD_RESPONSE));
        assertEquals("https://dfiles.com/rmv/abc123def/xyz789", DepositFiles.parseDeleteLink(UPLOAD_RESPONSE));
    }

    @Test(expected = RuntimeException.class)
    public void testParseDownloadLinkFailsWhenMissing() {
        DepositFiles.parseDownloadLink("<html><body>Error</body></html>");
    }

    @Test
    public void testBaseUrlIsTheLiveDomain() {
        assertEquals("https://dfiles.com", DepositFiles.BASE_URL);
    }
}
