package neembuu.uploader.uploaders;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how OneFichier reads the 1fichier.com homepage and upload result page.
 * The homepage fixture is trimmed from the 1fichier.com homepage as captured
 * in October 2026. The result page fixture follows the links the plugin
 * expects; its exact live layout has not been confirmed.
 */
public class OneFichierTest {

    private static final String UPLOAD_FORM =
            "<div class=\"upform\">"
            + "<form enctype=\"multipart/form-data\" id=\"files\" action=\"https://up2.1fichier.com/upload.cgi?id=XHqE0soLPU\" method=\"post\" autocomplete=\"off\">"
            + "<label class=\"fileUpload ui-button\" for=\"fileh\">"
            + "<input type=\"file\" name=\"file[]\" id=\"fileh\" multiple=\"multiple\" class=\"file-handler\">"
            + "</label>"
            + "<input type=\"checkbox\" name=\"send_ssl\" id=\"send_ssl\" checked=\"checked\">"
            + "<select class=\"do_selector3\" name=\"domain\" id=\"domain\">"
            + "<option value=\"0\">1fichier.com</option><option value=\"1\">alterupload.com</option>"
            + "</select>"
            + "<input type=\"text\" name=\"dpass\" id=\"dpass\" value=\"\">"
            + "<input type=\"text\" name=\"user\" id=\"user\" value=\"\">"
            + "<button type=\"submit\" id=\"sub\" name=\"submit\" class=\"btn-general btn-orange up-btn\">Send</button>"
            + "</form>"
            + "</div>";

    private static final String OTHER_FORM = "<form action=\"/search.pl\"><input name=\"q\"></form>";

    private static final String RESULT_PAGE =
            "<html><body><table>"
            + "<tr><td>Download link</td><td><a href=\"https://1fichier.com/?a1b2c3d4e5f6g7h8i9j0\">"
            + "https://1fichier.com/?a1b2c3d4e5f6g7h8i9j0</a></td></tr>"
            + "<tr><td>Remove link</td><td>https://1fichier.com/remove/a1b2c3d4e5f6g7h8i9j0/XyZ12</td></tr>"
            + "</table></body></html>";

    private static Document page(String... parts) {
        StringBuilder body = new StringBuilder("<html><body>");
        for (String part : parts) {
            body.append(part);
        }
        return Jsoup.parse(body.append("</body></html>").toString());
    }

    @Test
    public void testFindUploadUrlOnHomepage() {
        assertEquals("https://up2.1fichier.com/upload.cgi?id=XHqE0soLPU",
                OneFichier.findUploadUrl(page(UPLOAD_FORM)));
    }

    @Test
    public void testFindUploadUrlSkipsOtherForms() {
        assertEquals("https://up2.1fichier.com/upload.cgi?id=XHqE0soLPU",
                OneFichier.findUploadUrl(page(OTHER_FORM, UPLOAD_FORM)));
    }

    @Test
    public void testFindUploadUrlReturnsNullWhenMissing() {
        assertNull(OneFichier.findUploadUrl(page(OTHER_FORM)));
        assertNull(OneFichier.findUploadUrl(page()));
    }

    @Test
    public void testResultPageUrlFromRelativeLocation() {
        assertEquals("https://up2.1fichier.com/end.pl?xid=XHqE0soLPU",
                OneFichier.resultPageUrl("https://up2.1fichier.com/", "end.pl?xid=XHqE0soLPU"));
    }

    @Test
    public void testResultPageUrlFromAbsoluteLocation() {
        assertEquals("https://up2.1fichier.com/end.pl?xid=XHqE0soLPU",
                OneFichier.resultPageUrl("https://up2.1fichier.com/",
                        "https://up2.1fichier.com/end.pl?xid=XHqE0soLPU"));
    }

    @Test
    public void testParseLinksFromResultPage() {
        assertEquals("https://1fichier.com/?a1b2c3d4e5f6g7h8i9j0", OneFichier.parseDownloadLink(RESULT_PAGE));
        assertEquals("https://1fichier.com/remove/a1b2c3d4e5f6g7h8i9j0/XyZ12", OneFichier.parseDeleteLink(RESULT_PAGE));
    }

    @Test
    public void testParseLinksReturnNullWhenMissing() {
        String errorPage = "<html><body><div class=\"bloc2\">Upload error</div></body></html>";
        assertNull(OneFichier.parseDownloadLink(errorPage));
        assertNull(OneFichier.parseDeleteLink(errorPage));
    }
}
