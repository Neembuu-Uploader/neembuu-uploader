package neembuu.uploader.uploaders;

import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how MediaFire reads the XML responses of the MediaFire Core API
 * ({@code upload/simple} and {@code upload/poll_upload}). The fixtures follow
 * the examples in https://www.mediafire.com/developers/core_api/1.5/upload/
 */
public class MediaFireTest {

    private static final String SIMPLE_UPLOAD_SUCCESS =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<response><action>upload/simple</action>"
            + "<doupload><result>0</result><key>617cbd5e21829a53e133cd3bb1ad5d80</key></doupload>"
            + "<server>live</server><result>Success</result><new_key>yes</new_key>"
            + "<current_api_version>1.5</current_api_version></response>";

    private static final String SIMPLE_UPLOAD_ERROR =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<response><action>upload/simple</action>"
            + "<doupload><result>0</result><key>617cbd5e21829a53e133cd3bb1ad5d80</key></doupload>"
            + "<message>The supplied Session Token is expired or invalid</message><error>105</error>"
            + "<result>Error</result><current_api_version>1.5</current_api_version></response>";

    /** Answer of the upload server to a request it rejects (JSON, no XML). */
    private static final String UPLOAD_SERVER_JSON_ERROR =
            "{\"action\":\"upload-server\",\"error\":99999,"
            + "\"message\":\"missing requirement: Missing \\\"x-filename\\\" header\",\"result\":\"Error\"}";

    private static final String POLL_COMPLETE =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<response><action>upload/poll_upload</action>"
            + "<doupload><result>0</result><status>99</status>"
            + "<description>No more requests for this key</description><fileerror></fileerror>"
            + "<quickkey>l5dbj2ejhefal2g</quickkey><filename>avatar(2).png</filename><size>7763</size></doupload>"
            + "<result>Success</result><current_api_version>1.5</current_api_version></response>";

    private static final String POLL_IN_PROGRESS =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<response><action>upload/poll_upload</action>"
            + "<doupload><result>0</result><status>17</status>"
            + "<description>Storage in progress</description><fileerror></fileerror>"
            + "<quickkey></quickkey></doupload>"
            + "<result>Success</result><current_api_version>1.5</current_api_version></response>";

    /** Live answer of poll_upload.php to an unknown key. */
    private static final String POLL_INVALID_KEY =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<response><action>upload/poll_upload</action>"
            + "<message>One or more parameters for this request are invalid</message><error>129</error>"
            + "<result>Error</result><current_api_version>1.5</current_api_version></response>";

    @Test
    public void testParseUploadKey() {
        assertEquals("617cbd5e21829a53e133cd3bb1ad5d80", MediaFire.parseUploadKey(SIMPLE_UPLOAD_SUCCESS));
    }

    @Test
    public void testParseUploadKeyReturnsNullWhenResultIsNotSuccess() {
        assertNull(MediaFire.parseUploadKey(SIMPLE_UPLOAD_ERROR));
    }

    @Test
    public void testParseUploadKeyReturnsNullWhenElementsMissing() {
        assertNull(MediaFire.parseUploadKey(UPLOAD_SERVER_JSON_ERROR));
        assertNull(MediaFire.parseUploadKey(""));
        assertNull(MediaFire.parseUploadKey(null));
        assertNull(MediaFire.parseUploadKey(
                "<response><doupload><result>0</result><key></key></doupload><result>Success</result></response>"));
    }

    @Test
    public void testParsePollComplete() {
        assertEquals(MediaFire.UPLOAD_COMPLETE_STATUS, MediaFire.parsePollStatus(POLL_COMPLETE));
        assertEquals("l5dbj2ejhefal2g", MediaFire.parseQuickKey(POLL_COMPLETE));
    }

    @Test
    public void testParsePollInProgress() {
        assertEquals("17", MediaFire.parsePollStatus(POLL_IN_PROGRESS));
        assertEquals("", MediaFire.parseQuickKey(POLL_IN_PROGRESS));
    }

    @Test
    public void testParsePollReturnsNullWhenElementsMissing() {
        assertNull(MediaFire.parsePollStatus(POLL_INVALID_KEY));
        assertNull(MediaFire.parseQuickKey(POLL_INVALID_KEY));
        assertNull(MediaFire.parsePollStatus(null));
    }

    @Test
    public void testDownloadLink() {
        assertEquals("http://www.mediafire.com/download/l5dbj2ejhefal2g/", MediaFire.downloadLink("l5dbj2ejhefal2g"));
    }
}
