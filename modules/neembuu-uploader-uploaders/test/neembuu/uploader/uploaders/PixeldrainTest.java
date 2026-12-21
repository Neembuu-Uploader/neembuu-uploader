package neembuu.uploader.uploaders;

import neembuu.uploader.accounts.PixeldrainAccount;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how Pixeldrain builds its requests and reads the pixeldrain API
 * responses. The fixtures follow the API documentation at
 * https://pixeldrain.com/api (source: res/include/md/api.md, api_file.md and
 * api_user.md of github.com/Fornaxian/pixeldrain_web).
 */
public class PixeldrainTest {

    /** Example API key of the curl example in the docs. */
    private static final String EXAMPLE_KEY = "5f45f184-64bb-4eaa-be19-4a5f0459db49";

    private static final String PUT_SUCCESS =
            "{\"success\": true, \"id\": \"abc123\", \"name\": \"file_name.txt\", \"size\": 123456}";

    private static final String PUT_FILE_TOO_LARGE =
            "{\"success\": false, \"value\": \"file_too_large\","
            + " \"message\": \"The file you tried to upload is too large\"}";

    private static final String AUTHENTICATION_REQUIRED =
            "{\"success\": false, \"value\": \"authentication_required\","
            + " \"message\": \"This request requires an API key, see the Authentication chapter\"}";

    private static final String KEY_PERMISSION_DENIED =
            "{\"success\": false, \"value\": \"key_permission_denied\","
            + " \"message\": \"The API key does not have the permission required by this endpoint\"}";

    private static final String USER_INFO =
            "{\"id\": \"8e08a626-040e-417e-8713-a0f43737a235\", \"username\": \"some_user\","
            + " \"can_upload\": true,"
            + " \"subscription\": {\"id\": \"prepaid\", \"name\": \"Prepaid\", \"type\": \"prepaid\","
            + " \"file_size_limit\": 107374182400, \"file_expiry_days\": 0, \"storage_space\": -1},"
            + " \"storage_space_used\": 1234567890, \"file_count\": 420}";

    @Test
    public void testAuthorizationHeaderUsesEmptyUserNameAndKeyAsPassword() {
        assertEquals("Basic OjVmNDVmMTg0LTY0YmItNGVhYS1iZTE5LTRhNWYwNDU5ZGI0OQ==",
                PixeldrainAccount.authorizationHeader(EXAMPLE_KEY));
    }

    @Test
    public void testUploadUrl() {
        assertEquals("https://pixeldrain.com/api/file/file_name.txt", Pixeldrain.uploadUrl("file_name.txt"));
    }

    @Test
    public void testUploadUrlEncodesTheNameAsAPathSegment() {
        assertEquals("https://pixeldrain.com/api/file/my%20file%20%2B%20%C3%A8%3F%23%2F.txt",
                Pixeldrain.uploadUrl("my file + \u00e8?#/.txt"));
    }

    @Test
    public void testParseFileId() {
        assertEquals("abc123", Pixeldrain.parseFileId(PUT_SUCCESS));
        assertEquals("https://pixeldrain.com/u/abc123", Pixeldrain.downloadLink("abc123"));
    }

    @Test
    public void testParseFileIdOnErrors() {
        assertNull(Pixeldrain.parseFileId(PUT_FILE_TOO_LARGE));
        assertNull(Pixeldrain.parseFileId(AUTHENTICATION_REQUIRED));
        assertNull(Pixeldrain.parseFileId("{\"success\": true}"));
        assertNull(Pixeldrain.parseFileId("<html><body>502 Bad Gateway</body></html>"));
        assertEquals("file_too_large: The file you tried to upload is too large",
                Pixeldrain.parseError(PUT_FILE_TOO_LARGE));
        assertEquals("not json", Pixeldrain.parseError("not json"));
    }

    @Test
    public void testParseFileSizeLimit() {
        assertEquals(107374182400L, PixeldrainAccount.parseFileSizeLimit(USER_INFO));
        assertEquals(0L, PixeldrainAccount.parseFileSizeLimit("{\"username\": \"some_user\"}"));
        assertEquals(0L, PixeldrainAccount.parseFileSizeLimit(KEY_PERMISSION_DENIED));
        assertEquals(0L, PixeldrainAccount.parseFileSizeLimit("not json"));
    }

    @Test
    public void testParseErrorValue() {
        assertEquals("authentication_required", PixeldrainAccount.parseErrorValue(AUTHENTICATION_REQUIRED));
        assertEquals(PixeldrainAccount.KEY_PERMISSION_DENIED, PixeldrainAccount.parseErrorValue(KEY_PERMISSION_DENIED));
        assertNull(PixeldrainAccount.parseErrorValue(USER_INFO));
        assertNull(PixeldrainAccount.parseErrorValue(PUT_SUCCESS));
        assertNull(PixeldrainAccount.parseErrorValue("not json"));
        assertEquals("authentication_required: This request requires an API key, see the Authentication chapter",
                PixeldrainAccount.parseErrorMessage(AUTHENTICATION_REQUIRED));
    }
}
