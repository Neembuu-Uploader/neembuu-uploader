package neembuu.uploader.uploaders;

import java.io.ByteArrayInputStream;
import java.util.List;
import neembuu.uploader.accounts.RapidGatorAccount;
import org.apache.http.NameValuePair;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how RapidGator and RapidGatorAccount read the JSON responses of the
 * RapidGator API v2. The fixtures are the examples of the official docs:
 * https://rapidgator.net/article/api/user#login and
 * https://rapidgator.net/article/api/file#upload / #upload_info
 */
public class RapidGatorTest {

    private static final String LOGIN_SUCCESS =
            "{\"response\":{\"token\":\"od07ie02nbgq3tu9t9k36qkqi4\","
            + "\"user\":{\"email\":\"john@example.com\",\"is_premium\":false,\"premium_end_time\":null,"
            + "\"state\":1,\"state_label\":\"Activated\",\"traffic\":{\"total\":null,\"left\":null},"
            + "\"storage\":{\"total\":\"4398046511104\",\"left\":4398035213138},"
            + "\"upload\":{\"max_file_size\":2147483648,\"nb_pipes\":5},"
            + "\"remote_upload\":{\"max_nb_jobs\":200,\"refresh_time\":60}}},"
            + "\"status\":200,\"details\":null}";

    private static final String LOGIN_WRONG_PASSWORD =
            "{\"response\":null,\"status\":401,\"details\":\"Error: Login or password is wrong\"}";

    private static final String LOGIN_INVALID_2FA =
            "{\"response\":null,\"status\":401,\"details\":\"Error: Invalid auth code\"}";

    /** file/upload: a new session, the file must be posted to url. */
    private static final String UPLOAD_STARTED =
            "{\"response\":{\"upload\":{\"upload_id\":\"0la4fzVZUMUulOliVcleXY0Kn9nmJGAy\","
            + "\"url\":\"http:\\/\\/pr3.rapidgator.net\\/?r=upload\\/api&uuid=0la4fzVZUMUulOliVcleXY0Kn9nmJGAy&sid=6eo5bhrslh3lggb8kmu8lgk781\","
            + "\"file\":[],\"state\":0,\"state_label\":\"Uploading\"}},"
            + "\"status\":200,\"details\":null}";

    /** file/upload (instant upload) and file/upload_info once done. */
    private static final String UPLOAD_DONE =
            "{\"response\":{\"upload\":{\"upload_id\":\"gZLrDievNf316Br6aBuPHvfCi3YimgGx\",\"url\":null,"
            + "\"file\":{\"file_id\":\"fa875898f95d1d7b6f64cc80f59e1674\",\"mode\":0,\"mode_label\":\"Public\","
            + "\"folder_id\":\"\",\"name\":\"test-setup.exe\",\"hash\":\"097aa1113bf9c60994c2425c7547b760\","
            + "\"size\":597304,\"created\":1466609058,"
            + "\"url\":\"http:\\/\\/rapidgator.net\\/file\\/fa875898f95d1d7b6f64cc80f59e1674\\/test-setup.exe\"},"
            + "\"state\":2,\"state_label\":\"Done\"}},"
            + "\"status\":200,\"details\":null}";

    private static final String UPLOAD_INFO_FAIL =
            "{\"response\":{\"upload\":{\"upload_id\":\"0la4fzVZUMUulOliVcleXY0Kn9nmJGAy\",\"url\":\"\","
            + "\"file\":[],\"state\":3,\"state_label\":\"Fail\"}},"
            + "\"status\":200,\"details\":null}";

    private static final String UPLOAD_ERROR =
            "{\"response\":null,\"status\":400,\"details\":\"Error: You can't create more than 10 copies of the same file\"}";

    private static final String USER_NOT_FOUND =
            "{\"response\":null,\"status\":404,\"details\":\"Error: User not found\"}";

    @Test
    public void testParseLoginSuccess() {
        assertEquals("od07ie02nbgq3tu9t9k36qkqi4", RapidGatorAccount.parseLoginToken(LOGIN_SUCCESS));
        assertFalse(RapidGatorAccount.parseIsPremium(LOGIN_SUCCESS));
        assertEquals(2147483648L, RapidGatorAccount.parseMaxFileSize(LOGIN_SUCCESS));
        assertTrue(RapidGatorAccount.parseIsPremium(LOGIN_SUCCESS.replace("\"is_premium\":false", "\"is_premium\":true")));
    }

    @Test
    public void testParseLoginErrors() {
        assertNull(RapidGatorAccount.parseLoginToken(LOGIN_WRONG_PASSWORD));
        assertEquals("Error: Login or password is wrong", RapidGatorAccount.parseErrorDetails(LOGIN_WRONG_PASSWORD));
        assertNull(RapidGatorAccount.parseLoginToken(LOGIN_INVALID_2FA));
        assertEquals("Error: Invalid auth code", RapidGatorAccount.parseErrorDetails(LOGIN_INVALID_2FA));
        assertFalse(RapidGatorAccount.parseIsPremium(LOGIN_WRONG_PASSWORD));
        assertEquals(-1L, RapidGatorAccount.parseMaxFileSize(LOGIN_WRONG_PASSWORD));
    }

    @Test
    public void testParseLoginMalformed() {
        assertNull(RapidGatorAccount.parseLoginToken(null));
        assertNull(RapidGatorAccount.parseLoginToken(""));
        assertNull(RapidGatorAccount.parseLoginToken("<html>blocked</html>"));
        assertNull(RapidGatorAccount.parseLoginToken("{\"response\":{\"token\":\"\"},\"status\":200,\"details\":null}"));
        assertNull(RapidGatorAccount.parseLoginToken("{\"response\":{\"token\":\"abc\"},\"status\":500,\"details\":null}"));
        assertEquals("Unreadable response", RapidGatorAccount.parseErrorDetails("<html>blocked</html>"));
        assertEquals("Error status 503", RapidGatorAccount.parseErrorDetails("{\"response\":null,\"status\":503,\"details\":null}"));
        assertEquals(-1L, RapidGatorAccount.parseMaxFileSize("{\"response\":{\"token\":\"abc\",\"user\":{}},\"status\":200}"));
    }

    @Test
    public void testParseUploadStarted() {
        JSONObject upload = RapidGator.parseUpload(UPLOAD_STARTED);
        assertNotNull(upload);
        assertEquals(RapidGator.STATE_UPLOADING, RapidGator.uploadState(upload));
        assertEquals("0la4fzVZUMUulOliVcleXY0Kn9nmJGAy", RapidGator.uploadId(upload));
        assertEquals("http://pr3.rapidgator.net/?r=upload/api&uuid=0la4fzVZUMUulOliVcleXY0Kn9nmJGAy&sid=6eo5bhrslh3lggb8kmu8lgk781",
                RapidGator.uploadUrl(upload));
        assertNull(RapidGator.downloadLink(upload));
    }

    @Test
    public void testParseUploadDone() {
        JSONObject upload = RapidGator.parseUpload(UPLOAD_DONE);
        assertNotNull(upload);
        assertEquals(RapidGator.STATE_DONE, RapidGator.uploadState(upload));
        assertNull(RapidGator.uploadUrl(upload));
        assertEquals("http://rapidgator.net/file/fa875898f95d1d7b6f64cc80f59e1674/test-setup.exe",
                RapidGator.downloadLink(upload));
    }

    @Test
    public void testParseUploadFail() {
        JSONObject upload = RapidGator.parseUpload(UPLOAD_INFO_FAIL);
        assertNotNull(upload);
        assertEquals(RapidGator.STATE_FAIL, RapidGator.uploadState(upload));
        assertNull(RapidGator.uploadUrl(upload));
        assertNull(RapidGator.downloadLink(upload));
    }

    @Test
    public void testParseUploadErrors() {
        assertNull(RapidGator.parseUpload(UPLOAD_ERROR));
        assertEquals("Error: You can't create more than 10 copies of the same file",
                RapidGatorAccount.parseErrorDetails(UPLOAD_ERROR));
        assertNull(RapidGator.parseUpload(null));
        assertNull(RapidGator.parseUpload("not json"));
        assertNull(RapidGator.parseUpload("{\"response\":{},\"status\":200,\"details\":null}"));
        assertEquals(-1, RapidGator.uploadState(new JSONObject()));
        assertNull(RapidGator.uploadId(new JSONObject()));
    }

    @Test
    public void testIsTokenRejected() {
        assertTrue(RapidGator.isTokenRejected(LOGIN_WRONG_PASSWORD));
        assertTrue(RapidGator.isTokenRejected(USER_NOT_FOUND));
        assertFalse(RapidGator.isTokenRejected(UPLOAD_ERROR));
        assertFalse(RapidGator.isTokenRejected(UPLOAD_STARTED));
        assertFalse(RapidGator.isTokenRejected("<html></html>"));
        assertFalse(RapidGator.isTokenRejected(null));
    }

    @Test
    public void testUploadParams() {
        List<NameValuePair> params = RapidGator.uploadParams("tok", "test-setup.exe", "aed49fdd25ae495e44375f6636aed59c", 310452L);
        assertEquals(4, params.size());
        assertParam(params, "token", "tok");
        assertParam(params, "name", "test-setup.exe");
        assertParam(params, "hash", "aed49fdd25ae495e44375f6636aed59c");
        assertParam(params, "size", "310452");

        List<NameValuePair> info = RapidGator.uploadInfoParams("tok", "0la4fzVZUMUulOliVcleXY0Kn9nmJGAy");
        assertEquals(2, info.size());
        assertParam(info, "token", "tok");
        assertParam(info, "upload_id", "0la4fzVZUMUulOliVcleXY0Kn9nmJGAy");
    }

    @Test
    public void testMaxFileSize() {
        assertEquals(2147483648L, RapidGator.maxFileSize(2147483648L));
        assertEquals(RapidGator.DEFAULT_MAX_FILE_SIZE, RapidGator.maxFileSize(-1));
    }

    @Test
    public void testMd5Hex() throws Exception {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e",
                RapidGator.md5Hex(new ByteArrayInputStream(new byte[0])));
        assertEquals("900150983cd24fb0d6963f7d28e17f72",
                RapidGator.md5Hex(new ByteArrayInputStream("abc".getBytes("US-ASCII"))));
    }

    private static void assertParam(List<NameValuePair> params, String name, String value) {
        for (NameValuePair p : params) {
            if (name.equals(p.getName())) {
                assertEquals(value, p.getValue());
                return;
            }
        }
        fail("Missing parameter " + name);
    }
}
