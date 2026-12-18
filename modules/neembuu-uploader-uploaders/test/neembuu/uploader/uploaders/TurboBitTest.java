package neembuu.uploader.uploaders;

import neembuu.uploader.accounts.TurboBitAccount;
import neembuu.uploader.accounts.TurboBitAccount.LoginResult;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how TurboBit builds its API calls and reads the answers.
 * Fixtures come from anonymous calls to app.turbobit.net/api and the upload
 * server, and from the site's JavaScript (for the answers that need an account
 * or a real upload).
 */
public class TurboBitTest {

    /** POST /api/upload/urls {"count":1}, live answer. */
    private static final String UPLOAD_URLS =
            "{\"urls\":[\"https:\\/\\/s345.turbobit.net\\/uploadfile\"]}";

    /** POST to the upload server without a file, live answer. */
    private static final String UPLOAD_ERROR =
            "{\"result\":false,\"message\":\"\\u041e\\u0448\\u0438\\u0431\\u043a\\u0430 \\u0437\\u0430\\u0433\\u0440\\u0443\\u0437\\u043a\\u0438 \\u0444\\u0430\\u0439\\u043b\\u0430\"}";

    /** A successful upload: the site reads "id" (not confirmed live). */
    private static final String UPLOAD_OK = "{\"result\":true,\"id\":\"o99r7k248hdv\"}";

    /** POST /api/user/app/id as an anonymous visitor, live answer. */
    private static final String APP_ID_ANONYMOUS = "{\"appId\":null}";

    /** POST /api/auth/login without email and password, live answer (HTTP 422). */
    private static final String LOGIN_VALIDATION_FAILED =
            "{\"error_name\":\"validation_failed\",\"data\":{\"email\":[\"The email field is required.\"],"
            + "\"password\":[\"The password field is required.\"]}}";

    @Test
    public void testBuildLoginRequest() throws Exception {
        JSONObject request = TurboBitAccount.buildLoginRequest("me@example.com", "secret");
        assertEquals("me@example.com", request.getString("email"));
        assertEquals("secret", request.getString("password"));
        assertTrue(request.getBoolean("captcha"));
        assertEquals("", request.getString("captchaResponse"));
        assertEquals(0, request.getInt("captchaIndex"));
    }

    @Test
    public void testClassifyLogin() {
        assertEquals(LoginResult.OK, TurboBitAccount.classifyLogin(200, "{\"success\":true}"));
        assertEquals(LoginResult.OK, TurboBitAccount.classifyLogin(204, ""));
        assertEquals(LoginResult.INVALID_LOGIN, TurboBitAccount.classifyLogin(422, LOGIN_VALIDATION_FAILED));
        assertEquals(LoginResult.INVALID_LOGIN,
                TurboBitAccount.classifyLogin(400, "{\"error_name\":\"password_incorrect\",\"data\":{\"needCaptcha\":false}}"));
        assertEquals(LoginResult.CAPTCHA_REQUIRED,
                TurboBitAccount.classifyLogin(400, "{\"error_name\":\"password_incorrect\",\"data\":{\"needCaptcha\":true}}"));
        assertEquals(LoginResult.CAPTCHA_REQUIRED,
                TurboBitAccount.classifyLogin(400, "{\"error_name\":\"invalid_captcha\"}"));
        assertEquals(LoginResult.TOO_MANY_REQUESTS, TurboBitAccount.classifyLogin(429, ""));
        assertEquals(LoginResult.ERROR, TurboBitAccount.classifyLogin(500, "<html>Server error</html>"));
        assertEquals(LoginResult.ERROR, TurboBitAccount.classifyLogin(400, "{\"error_name\":\"something_new\"}"));
    }

    @Test
    public void testParseAppId() throws Exception {
        assertEquals("", TurboBitAccount.parseAppId(APP_ID_ANONYMOUS));
        assertEquals("12345", TurboBitAccount.parseAppId("{\"appId\":12345}"));
        assertEquals("", TurboBitAccount.parseAppId("{}"));
    }

    @Test
    public void testParseUploadUrl() throws Exception {
        assertEquals("https://s345.turbobit.net/uploadfile", TurboBit.parseUploadUrl(UPLOAD_URLS));
    }

    @Test(expected = Exception.class)
    public void testParseUploadUrlFailsWhenEmpty() throws Exception {
        TurboBit.parseUploadUrl("{\"urls\":[]}");
    }

    @Test
    public void testParseFileIdAndLink() throws Exception {
        String id = TurboBit.parseFileId(UPLOAD_OK);
        assertEquals("o99r7k248hdv", id);
        assertEquals("https://turbobit.net/o99r7k248hdv.html", TurboBit.buildDownloadLink(id));
    }

    @Test
    public void testParseFileIdFailsOnUploadError() {
        try {
            TurboBit.parseFileId(UPLOAD_ERROR);
            fail("Expected an exception");
        } catch (Exception ex) {
            assertTrue(ex.getMessage(), ex.getMessage().contains("\u041e\u0448\u0438\u0431\u043a\u0430"));
        }
    }

    @Test
    public void testConstants() {
        assertEquals("fd1", TurboBit.APPTYPE);
        assertEquals("https://app.turbobit.net/api", TurboBitAccount.API_URL);
    }
}
