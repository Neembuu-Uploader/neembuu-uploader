package neembuu.uploader.uploaders;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import neembuu.uploader.accounts.EdiskCzAccount;
import org.apache.http.NameValuePair;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how EdiskCz finds the upload URL, reads the upload response and the
 * files page, and how EdiskCzAccount builds the login request.
 */
public class EdiskCzTest {

    /**
     * Trimmed from the live homepage (December 2026): the jQuery-File-Upload
     * widget, the "log in" link of the top bar and the login form.
     */
    private static final String HOMEPAGE =
            "<html><body>"
            + "<div id=\"topBar\" class=\"sticky\"><ul class=\"top-links list-inline pull-right\">"
            + "<li><a class=\"no-text-underline\" href=\"/registrace/\">Registrovat</a></li>"
            + "<li><a class=\"no-text-underline\" href=\"/account/login/\">Přihlásit</a></li>"
            + "</ul></div>"
            + "<div class=\"fileupload-container\"><div class=\"dropzone-inner\">"
            + "<span class=\"btn btn-orange fileinput-button pull-right margin-top-0\">"
            + "<input class=\"fileupload\" type=\"file\" name=\"files[]\" multiple"
            + " data-url=\"https://data12.edisk.cz/uploader/multiupload/0123456789abcdef0123456789abcdef?locale=cs\""
            + " data-dropzone=\"#dropzone\">"
            + "</span></div></div>"
            + "<form action=\"/account/login/\" method=\"POST\" enctype=\"multipart/form-data\""
            + " name=\"Form_Login_form\" id=\"Form_Login_form\" class=\"clearfix\">"
            + "<input type=\"text\" id=\"email\" name=\"email\" value=\"\" size=\"100\" tabindex=\"1\">"
            + "<input type=\"password\" id=\"password\" name=\"password\" value=\"\" tabindex=\"2\">"
            + "<input type=\"checkbox\" id=\"remember\" name=\"remember\" value=\"1\" tabindex=\"3\">"
            + "<input type=\"hidden\" id=\"last_uri\" name=\"last_uri\" value=\"\">"
            + "<input type=\"submit\" id=\"login\" name=\"login\" value=\"Přihlásit\">"
            + "<input type=\"hidden\" id=\"form_id\" name=\"form_id\" value=\"Form_Login\">"
            + "<input type=\"hidden\" id=\"model_id\" name=\"model_id\" value=\"0\">"
            + "</form>"
            + "</body></html>";

    /**
     * The same page as seen by a logged-in user: the top bar without the
     * "log in" link, no login form.
     */
    private static final String HOMEPAGE_LOGGED_IN =
            "<html><body>"
            + "<div id=\"topBar\" class=\"sticky\"><ul class=\"top-links list-inline pull-right\">"
            + "<li><a class=\"no-text-underline\" href=\"/files/mydownloads/\">Moje soubory</a></li>"
            + "</ul></div>"
            + "<input class=\"fileupload\" type=\"file\" name=\"files[]\" multiple"
            + " data-url=\"https://data12.edisk.cz/uploader/multiupload/0123456789abcdef0123456789abcdef?locale=cs\">"
            + "</body></html>";

    /**
     * Trimmed from an archived files page (https://www.edisk.cz/files/group/&lt;hash&gt;/,
     * Wayback Machine, February 2023), the page that lists the uploaded files.
     * The delete hash is made up.
     */
    private static final String FILES_PAGE =
            "<html><body>"
            + "<form class=\"filesgroup margin-top-20\" method=\"POST\""
            + " action=\"/files/group/5dadde854315eb62e4d86561cd411439/\" enctype=\"multipart/form-data\">"
            + "<div class=\"row files-row\">"
            + "<div class=\"col-sm-12\">Odkaz na soubor <span class=\"color-text\">Vyrazy.pdf</span></div>"
            + "<div class=\"col-sm-8\"><div class=\"\">"
            + "<input class=\"form-control\" title=\"\" value=\"https://www.edisk.cz/stahni/35560/vyrazy.pdf_366.66KB.html/\">"
            + "</div></div>"
            + "<div class=\"col-sm-8 margin-top-10 softhide\">Odkaz pro odstranění souboru</div>"
            + "<div class=\"col-sm-8 softhide\">"
            + "<input class=\"form-control\" title=\"\" value=\"https://www.edisk.cz/smazat/00000000000000000000000000000000/\">"
            + "</div>"
            + "<div class=\"col-sm-12 softhide\"><input type=\"checkbox\" value=\"1\" checked name=\"private_8143666\"></div>"
            + "</div>"
            + "</form>"
            + "</body></html>";

    /**
     * The live files page of an upload whose files are gone (December 2026).
     */
    private static final String EMPTY_FILES_PAGE =
            "<html><body>"
            + "<form class=\"filesgroup margin-top-20\" method=\"POST\""
            + " action=\"/files/group/5dadde854315eb62e4d86561cd411439/\" enctype=\"multipart/form-data\">"
            + "<div class=\"row files-row\"><div class=\"col-sm-12\">"
            + "<div class=\"alert alert-warning\">Nebyly nalezeny žádné soubory</div>"
            + "</div></div>"
            + "</form>"
            + "</body></html>";

    /**
     * What the upload server answers to a GET before any file is posted
     * (December 2026); a successful POST adds the file to "files".
     */
    private static final String UPLOAD_RESPONSE_NO_FILES =
            "{\"files\":[],\"redirect_after\":\"https:\\/\\/data12.edisk.cz\\/uploader\\/verify\\/0123456789abcdef0123456789abcdef\\/\",\"accounts_id\":0}";

    /**
     * jQuery-File-Upload response for one uploaded file.
     */
    private static final String UPLOAD_RESPONSE_OK =
            "{\"files\":[{\"name\":\"test.zip\",\"size\":1024,\"type\":\"application\\/zip\"}],"
            + "\"redirect_after\":\"https:\\/\\/data12.edisk.cz\\/uploader\\/verify\\/0123456789abcdef0123456789abcdef\\/\","
            + "\"accounts_id\":0}";

    /**
     * jQuery-File-Upload response for a file the server refused.
     */
    private static final String UPLOAD_RESPONSE_FILE_ERROR =
            "{\"files\":[{\"name\":\"test.zip\",\"size\":1024,\"error\":\"File is too big\"}],"
            + "\"redirect_after\":\"https:\\/\\/data12.edisk.cz\\/uploader\\/verify\\/0123456789abcdef0123456789abcdef\\/\"}";

    @Test
    public void testFindUploadUrlOnHomepage() {
        assertEquals("https://data12.edisk.cz/uploader/multiupload/0123456789abcdef0123456789abcdef?locale=cs",
                EdiskCz.findUploadUrl(Jsoup.parse(HOMEPAGE)));
    }

    @Test
    public void testFindUploadUrlReturnsEmptyWhenMissing() {
        assertEquals("", EdiskCz.findUploadUrl(Jsoup.parse(FILES_PAGE)));
    }

    @Test
    public void testFindVerifyUrl() {
        assertEquals("https://data12.edisk.cz/uploader/verify/0123456789abcdef0123456789abcdef/",
                EdiskCz.findVerifyUrl(UPLOAD_RESPONSE_OK));
        assertEquals("https://data12.edisk.cz/uploader/verify/0123456789abcdef0123456789abcdef/",
                EdiskCz.findVerifyUrl(UPLOAD_RESPONSE_NO_FILES));
    }

    @Test
    public void testFindVerifyUrlReturnsEmptyOnBadResponse() {
        assertEquals("", EdiskCz.findVerifyUrl("<html>502 Bad Gateway</html>"));
        assertEquals("", EdiskCz.findVerifyUrl("{\"files\":[]}"));
    }

    @Test
    public void testFindUploadError() {
        assertNull(EdiskCz.findUploadError(UPLOAD_RESPONSE_OK));
        assertEquals("File is too big", EdiskCz.findUploadError(UPLOAD_RESPONSE_FILE_ERROR));
        assertNotNull(EdiskCz.findUploadError("<html>502 Bad Gateway</html>"));
    }

    @Test
    public void testBuildGroupUrl() {
        assertEquals("https://www.edisk.cz/files/group/0123456789abcdef0123456789abcdef/",
                EdiskCz.buildGroupUrl("https://data12.edisk.cz/uploader/verify/0123456789abcdef0123456789abcdef/"));
        assertNull(EdiskCz.buildGroupUrl("https://www.edisk.cz/"));
    }

    @Test
    public void testFindLinksOnFilesPage() {
        Document doc = Jsoup.parse(FILES_PAGE);
        assertEquals("https://www.edisk.cz/stahni/35560/vyrazy.pdf_366.66KB.html/", EdiskCz.findDownloadLink(doc));
        assertEquals("https://www.edisk.cz/smazat/00000000000000000000000000000000/", EdiskCz.findDeleteLink(doc));
    }

    @Test
    public void testFindLinksOnEmptyFilesPage() {
        Document doc = Jsoup.parse(EMPTY_FILES_PAGE);
        assertNull(EdiskCz.findDownloadLink(doc));
        assertNull(EdiskCz.findDeleteLink(doc));
    }

    @Test
    public void testBuildLoginParams() {
        Element form = EdiskCzAccount.findLoginForm(Jsoup.parse(HOMEPAGE));
        assertNotNull(form);
        List<NameValuePair> params = EdiskCzAccount.buildLoginParams(form, "user@example.com", "secret");
        Map<String, String> map = new HashMap<String, String>();
        for (NameValuePair pair : params) {
            map.put(pair.getName(), pair.getValue());
        }
        assertEquals("user@example.com", map.get("email"));
        assertEquals("secret", map.get("password"));
        assertEquals("1", map.get("remember"));
        assertEquals("Form_Login", map.get("form_id"));
        assertEquals("0", map.get("model_id"));
        assertEquals("", map.get("last_uri"));
        assertEquals("Přihlásit", map.get("login"));
        assertEquals(7, params.size());
    }

    @Test
    public void testFindLoginFormReturnsNullWhenMissing() {
        assertNull(EdiskCzAccount.findLoginForm(Jsoup.parse(FILES_PAGE)));
    }

    @Test
    public void testIsLoggedIn() {
        assertFalse(EdiskCzAccount.isLoggedIn(Jsoup.parse(HOMEPAGE)));
        assertTrue(EdiskCzAccount.isLoggedIn(Jsoup.parse(HOMEPAGE_LOGGED_IN)));
        assertFalse(EdiskCzAccount.isLoggedIn(Jsoup.parse("<html><body>502 Bad Gateway</body></html>")));
    }

    @Test
    public void testFindLoginError() {
        assertEquals("Špatný e-mail nebo heslo", EdiskCzAccount.findLoginError(Jsoup.parse(
                "<div class=\"alert alert-danger margin-bottom-30\"><p>Špatný e-mail nebo heslo</p></div>")));
        assertEquals("", EdiskCzAccount.findLoginError(Jsoup.parse(HOMEPAGE)));
    }
}
