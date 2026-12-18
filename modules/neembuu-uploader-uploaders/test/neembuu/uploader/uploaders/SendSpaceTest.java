package neembuu.uploader.uploaders;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how SendSpace finds the upload form on the SendSpace.com homepage.
 */
public class SendSpaceTest {

    private static final String LOGIN_FORM =
            "<form action=\"/login.html\" method=\"post\">"
            + "<input type=\"hidden\" name=\"action\" value=\"login\">"
            + "<input type=\"text\" name=\"username\">"
            + "<input type=\"password\" name=\"password\">"
            + "</form>";

    private static final String UPLOAD_FORM =
            "<form action=\"https://fs13u.sendspace.com/upload?SPEED_LIMIT=0&amp;MAX_FILE_SIZE=314572800\" method=\"post\">"
            + "<input type=\"hidden\" name=\"PROGRESS_URL\" value=\"https://fs13u.sendspace.com/progress\">"
            + "<input type=\"hidden\" name=\"js_enabled\" value=\"0\">"
            + "<input type=\"hidden\" name=\"signature\" value=\"abc123\">"
            + "<input type=\"hidden\" name=\"userid\" value=\"42\">"
            + "<input type=\"file\" name=\"upload_file[]\">"
            + "</form>";

    private static final String OTHER_FORM = "<form action=\"/search\"><input name=\"q\"></form>";

    private static Document page(String... forms) {
        StringBuilder body = new StringBuilder("<html><body>");
        for (String form : forms) {
            body.append(form);
        }
        return Jsoup.parse(body.append("</body></html>").toString());
    }

    /**
     * The current homepage has two forms: login, then upload.
     */
    @Test
    public void testFindUploadFormOnCurrentHomepage() {
        Element form = SendSpace.findUploadForm(page(LOGIN_FORM, UPLOAD_FORM));
        assertNotNull(form);
        assertEquals("https://fs13u.sendspace.com/upload?SPEED_LIMIT=0&MAX_FILE_SIZE=314572800", form.attr("action"));
        assertEquals("abc123", form.select("input[name=signature]").attr("value"));
        assertEquals("https://fs13u.sendspace.com/progress", form.select("input[name=PROGRESS_URL]").attr("value"));
        assertEquals("42", form.select("input[name=userid]").attr("value"));
    }

    /**
     * The upload form is found wherever it is on the page, as in the
     * older layout where it was the fourth form.
     */
    @Test
    public void testFindUploadFormInAnyPosition() {
        Element form = SendSpace.findUploadForm(page(LOGIN_FORM, OTHER_FORM, OTHER_FORM, UPLOAD_FORM));
        assertNotNull(form);
        assertEquals("abc123", form.select("input[name=signature]").attr("value"));
    }

    @Test
    public void testFindUploadFormReturnsNullWhenMissing() {
        assertNull(SendSpace.findUploadForm(page(LOGIN_FORM, OTHER_FORM)));
    }
}
