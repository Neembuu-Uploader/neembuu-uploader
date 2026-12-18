package neembuu.uploader.uploaders;

import java.util.Map;
import neembuu.uploader.accounts.KeepTwoShareAccount;
import neembuu.uploader.accounts.KeepTwoShareAccount.LoginError;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how Keep2Share builds its API calls and reads the answers.
 * Fixtures come from https://keep2share.github.io/api/, the examples in
 * https://github.com/keep2share/api and anonymous calls to the live API.
 */
public class KeepTwoShareTest {

    /** login, from the API docs. */
    private static final String LOGIN_OK =
            "{\"status\":\"success\",\"code\":200,\"auth_token\":\"cb9tg4rt9lom9gb5i6tudgqlse\"}";

    /** login when a reCAPTCHA is needed, from the API docs. */
    private static final String LOGIN_RECAPTCHA_REQUIRED =
            "{\"message\":\"Please verify your request via re captcha challenge\",\"status\":\"error\",\"code\":406,\"errorCode\":33}";

    /** login with a wrong password (as quoted in JDownloader's K2SApi plugin). */
    private static final String LOGIN_INVALID =
            "{\"message\":\"Invalid login or password\",\"status\":\"error\",\"code\":406,\"errorCode\":70}";

    /** login without credentials, live answer. */
    private static final String LOGIN_BAD_PARAMS =
            "{\"message\":\"Invalid request params\",\"status\":\"error\",\"code\":400,\"errorCode\":2}";

    /** requestReCaptcha, from the API docs. */
    private static final String RECAPTCHA =
            "{\"status\":\"success\",\"code\":200,\"challenge\":\"3fe7f38bba329\","
            + "\"captcha_url\":\"https://keep2share.cc/api/v2/reCaptcha.html?id=3fe7f38bba329\"}";

    /** getUploadFormData, from the API docs. */
    private static final String UPLOAD_FORM =
            "{\"status\":\"success\",\"code\":200,\"form_action\":\"http://file-api-26.keep2share.cc:8000/upload\","
            + "\"file_field\":\"file\",\"form_data\":{\"ajax\":true,\"params\":\"{}\",\"signature\":\"264567c43b813fce606d5a390b71\"}}";

    /** getUploadFormData without a valid token, live answer. */
    private static final String NOT_AUTHORIZED =
            "{\"message\":\"You are not authorized for this action\",\"status\":\"error\",\"code\":403,\"errorCode\":10}";

    /** The upload answer, from exampleAPI.php in keep2share/api. */
    private static final String UPLOAD_OK =
            "{\"status\":\"success\",\"success\":true,\"status_code\":200,"
            + "\"user_file_id\":\"cd4540513fe4d\",\"link\":\"https://k2s.cc/file/cd4540513fe4d\"}";

    @Test
    public void testBuildLoginRequest() throws Exception {
        JSONObject request = KeepTwoShareAccount.buildLoginRequest("me@example.com", "secret", null, null);
        assertEquals("me@example.com", request.getString("username"));
        assertEquals("secret", request.getString("password"));
        assertFalse(request.has("re_captcha_challenge"));
        assertFalse(request.has("re_captcha_response"));
    }

    @Test
    public void testBuildLoginRequestWithReCaptcha() throws Exception {
        JSONObject request = KeepTwoShareAccount.buildLoginRequest("me@example.com", "secret", "3fe7f38bba329", "03AGdBq2");
        assertEquals("3fe7f38bba329", request.getString("re_captcha_challenge"));
        assertEquals("03AGdBq2", request.getString("re_captcha_response"));
    }

    @Test
    public void testParseAuthToken() throws Exception {
        JSONObject answer = KeepTwoShareAccount.parseResponse(LOGIN_OK);
        assertTrue(KeepTwoShareAccount.isSuccess(answer));
        assertEquals("cb9tg4rt9lom9gb5i6tudgqlse", KeepTwoShareAccount.parseAuthToken(answer));
    }

    @Test(expected = Exception.class)
    public void testParseAuthTokenFailsOnError() throws Exception {
        KeepTwoShareAccount.parseAuthToken(KeepTwoShareAccount.parseResponse(LOGIN_RECAPTCHA_REQUIRED));
    }

    @Test
    public void testReCaptchaRequiredIsRecognised() throws Exception {
        JSONObject answer = KeepTwoShareAccount.parseResponse(LOGIN_RECAPTCHA_REQUIRED);
        assertFalse(KeepTwoShareAccount.isSuccess(answer));
        assertEquals(33, KeepTwoShareAccount.getErrorCode(answer));
        assertEquals(LoginError.CAPTCHA_REQUIRED, KeepTwoShareAccount.classifyLoginError(33));
    }

    @Test
    public void testLoginErrorsAreClassified() throws Exception {
        assertEquals(LoginError.INVALID_LOGIN,
                KeepTwoShareAccount.classifyLoginError(KeepTwoShareAccount.getErrorCode(KeepTwoShareAccount.parseResponse(LOGIN_INVALID))));
        assertEquals(LoginError.OTHER,
                KeepTwoShareAccount.classifyLoginError(KeepTwoShareAccount.getErrorCode(KeepTwoShareAccount.parseResponse(LOGIN_BAD_PARAMS))));
        assertEquals(LoginError.INVALID_CAPTCHA, KeepTwoShareAccount.classifyLoginError(31));
        assertEquals(LoginError.TOO_MANY_TRIES, KeepTwoShareAccount.classifyLoginError(71));
        assertEquals(LoginError.BANNED, KeepTwoShareAccount.classifyLoginError(72));
        assertEquals(-1, KeepTwoShareAccount.getErrorCode(KeepTwoShareAccount.parseResponse(LOGIN_OK)));
    }

    @Test
    public void testParseCaptchaChallenge() throws Exception {
        String[] challenge = KeepTwoShareAccount.parseCaptchaChallenge(KeepTwoShareAccount.parseResponse(RECAPTCHA));
        assertEquals("3fe7f38bba329", challenge[0]);
        assertEquals("https://keep2share.cc/api/v2/reCaptcha.html?id=3fe7f38bba329", challenge[1]);
    }

    @Test
    public void testBuildUploadFormDataRequest() throws Exception {
        JSONObject request = KeepTwoShare.buildUploadFormDataRequest("cb9tg4rt9lom9gb5i6tudgqlse");
        assertEquals("cb9tg4rt9lom9gb5i6tudgqlse", request.getString("auth_token"));
        assertEquals("/", request.getString("parent_id"));
    }

    @Test
    public void testParseUploadForm() throws Exception {
        KeepTwoShare.UploadForm form = KeepTwoShare.parseUploadForm(UPLOAD_FORM);
        assertEquals("http://file-api-26.keep2share.cc:8000/upload", form.formAction);
        assertEquals("file", form.fileField);
        Map<String, String> data = form.formData;
        assertEquals(3, data.size());
        assertEquals("true", data.get("ajax"));
        assertEquals("{}", data.get("params"));
        assertEquals("264567c43b813fce606d5a390b71", data.get("signature"));
    }

    @Test
    public void testParseUploadFormFailsWhenNotAuthorized() {
        try {
            KeepTwoShare.parseUploadForm(NOT_AUTHORIZED);
            fail("Expected an exception");
        } catch (Exception ex) {
            assertTrue(ex.getMessage(), ex.getMessage().contains("You are not authorized for this action"));
        }
    }

    @Test
    public void testParseDownloadLink() throws Exception {
        assertEquals("https://k2s.cc/file/cd4540513fe4d", KeepTwoShare.parseDownloadLink(UPLOAD_OK));
    }

    @Test
    public void testParseDownloadLinkFromIdOnly() throws Exception {
        assertEquals("https://k2s.cc/file/cd4540513fe4d",
                KeepTwoShare.parseDownloadLink("{\"status\":\"success\",\"user_file_id\":\"cd4540513fe4d\"}"));
    }

    @Test(expected = Exception.class)
    public void testParseDownloadLinkFailsOnError() throws Exception {
        KeepTwoShare.parseDownloadLink("{\"status\":\"error\",\"code\":400,\"message\":\"Upload error\"}");
    }

    @Test
    public void testApiUrl() {
        assertEquals("https://keep2share.cc/api/v2/", KeepTwoShareAccount.API_URL);
    }
}
