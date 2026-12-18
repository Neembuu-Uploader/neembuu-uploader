package neembuu.uploader.uploaders;

import neembuu.uploader.accounts.VimeoAccount;
import org.apache.http.message.BasicHeader;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how Vimeo builds the requests of the resumable (tus) upload and reads
 * the answers. Fixtures follow https://developer.vimeo.com/api/upload/videos
 * and the examples of the Vimeo OpenAPI description
 * (https://github.com/vimeo/openapi, schemas "video", "auth" and "legacy-error").
 */
public class VimeoTest {

    /** Answer of POST /me/videos?fields=uri,link,upload with approach tus. */
    private static final String CREATE_RESPONSE =
            "{\"uri\":\"/videos/258684937\",\"link\":\"https://vimeo.com/258684937\","
            + "\"upload\":{\"status\":\"in_progress\",\"approach\":\"tus\",\"size\":60000,"
            + "\"upload_link\":\"https://us-files.tus.vimeo.com/files/vimeo-prod-src-tus-us/0123456789abcdef\"}}";

    /** Same answer when the approach was not accepted (e.g. a post form was returned). */
    private static final String CREATE_RESPONSE_POST =
            "{\"uri\":\"/videos/258684937\",\"link\":\"https://vimeo.com/258684937\","
            + "\"upload\":{\"status\":\"in_progress\",\"approach\":\"post\",\"form\":\"<form></form>\"}}";

    /** Error 2204 from the "Handling errors" section of the upload guide. */
    private static final String ERROR_2204 =
            "{\"invalid_parameters\":[{\"field\":\"upload.approach\",\"error_code\":2230,"
            + "\"developer_message\":\"An invalid upload approach was provided. The only valid approaches for versions greater than 3.0 are `pull`, `post`, and `tus`.\"}],"
            + "\"developer_message\":\"The parameters passed to this API endpoint didn't pass Vimeo's validation. Please check the `invalid_parameters` list for more information.\","
            + "\"error_code\":2204}";

    /** Error 4101 (upload quota) from the upload guide. */
    private static final String ERROR_4101 =
            "{\"developer_message\":\"Basic users have limited disk space for a given period.\",\"error_code\":4101}";

    /** Answer of the API to a request without a valid token: HTTP 401. */
    private static final String ERROR_8003 =
            "{\"error\":\"Something strange occurred. Please get in touch with the app's creator.\",\"link\":null,"
            + "\"developer_message\":\"The app didn't receive the user's credentials.\",\"error_code\":8003}";

    /** Error 8002 (unrecognized token) from the upload guide. */
    private static final String ERROR_8002 =
            "{\"error\":\"You must provide a valid authenticated access token.\"}";

    /** Answer of GET /oauth/verify (schema "auth"). */
    private static final String VERIFY_UPLOAD =
            "{\"access_token\":\"01019a4a62aec63db077317ab7bb429db75652401e\",\"token_type\":\"bearer\","
            + "\"scope\":\"private create edit upload public\","
            + "\"app\":{\"name\":\"My app\",\"uri\":\"/apps/123\"},"
            + "\"user\":{\"name\":\"Jane Doe\",\"uri\":\"/users/152184\",\"link\":\"https://vimeo.com/user152184\"}}";

    private static final String VERIFY_PUBLIC_ONLY =
            "{\"access_token\":\"01019a4a62aec63db077317ab7bb429db75652401e\",\"token_type\":\"bearer\","
            + "\"scope\":\"public\",\"app\":{\"name\":\"My app\",\"uri\":\"/apps/123\"}}";

    @Test
    public void testBuildCreateVideoBody() throws Exception {
        JSONObject body = new JSONObject(Vimeo.buildCreateVideoBody("Ben plays piano.mp4", 60000L));
        assertEquals("tus", body.getJSONObject("upload").getString("approach"));
        assertEquals(60000L, body.getJSONObject("upload").getLong("size"));
        assertEquals("Ben plays piano.mp4", body.getString("name"));
    }

    @Test
    public void testParseUploadLink() {
        assertEquals("https://us-files.tus.vimeo.com/files/vimeo-prod-src-tus-us/0123456789abcdef",
                Vimeo.parseUploadLink(CREATE_RESPONSE));
    }

    @Test
    public void testParseUploadLinkWrongApproachOrError() {
        assertNull(Vimeo.parseUploadLink(CREATE_RESPONSE_POST));
        assertNull(Vimeo.parseUploadLink(ERROR_2204));
        assertNull(Vimeo.parseUploadLink("<html>Bad Gateway</html>"));
    }

    @Test
    public void testParseVideoLink() {
        assertEquals("https://vimeo.com/258684937", Vimeo.parseVideoLink(CREATE_RESPONSE));
        assertEquals("https://vimeo.com/258684937", Vimeo.parseVideoLink("{\"uri\":\"/videos/258684937\",\"link\":null}"));
        assertNull(Vimeo.parseVideoLink(ERROR_4101));
        assertNull(Vimeo.parseVideoLink("not json"));
    }

    @Test
    public void testParseOffset() {
        assertEquals(60000L, Vimeo.parseOffset(new BasicHeader("Upload-Offset", "60000")));
        assertEquals(0L, Vimeo.parseOffset(new BasicHeader("Upload-Offset", " 0 ")));
        assertEquals(-1L, Vimeo.parseOffset(null));
        assertEquals(-1L, Vimeo.parseOffset(new BasicHeader("Upload-Offset", "abc")));
    }

    @Test
    public void testIsVideoFile() {
        assertTrue(Vimeo.isVideoFile("holiday.MP4"));
        assertTrue(Vimeo.isVideoFile("my.clip.mov"));
        assertTrue(Vimeo.isVideoFile("film.mkv"));
        assertFalse(Vimeo.isVideoFile("song.mp3"));
        assertFalse(Vimeo.isVideoFile("picture.png"));
        assertFalse(Vimeo.isVideoFile("README"));
    }

    @Test
    public void testParseError() {
        assertEquals("The parameters passed to this API endpoint didn't pass Vimeo's validation. "
                + "Please check the `invalid_parameters` list for more information. (error code 2204)",
                VimeoAccount.parseError(ERROR_2204));
        assertEquals("Basic users have limited disk space for a given period. (error code 4101)",
                VimeoAccount.parseError(ERROR_4101));
        assertEquals("The app didn't receive the user's credentials. (error code 8003)",
                VimeoAccount.parseError(ERROR_8003));
        assertEquals("You must provide a valid authenticated access token.",
                VimeoAccount.parseError(ERROR_8002));
        assertNull(VimeoAccount.parseError(CREATE_RESPONSE));
        assertNull(VimeoAccount.parseError("<html></html>"));
    }

    @Test
    public void testVerifyToken() {
        assertTrue(VimeoAccount.hasUploadScope(VERIFY_UPLOAD));
        assertEquals("Jane Doe", VimeoAccount.parseUserName(VERIFY_UPLOAD));
        assertFalse(VimeoAccount.hasUploadScope(VERIFY_PUBLIC_ONLY));
        assertNull(VimeoAccount.parseUserName(VERIFY_PUBLIC_ONLY));
        assertFalse(VimeoAccount.hasUploadScope(ERROR_8003));
    }

    @Test
    public void testAuthorizationHeader() {
        assertEquals("bearer 01019a4a62aec63db077317ab7bb429db75652401e",
                VimeoAccount.authorizationHeader(" 01019a4a62aec63db077317ab7bb429db75652401e "));
    }
}
