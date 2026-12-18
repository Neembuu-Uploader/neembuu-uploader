package neembuu.uploader.uploaders;

import neembuu.uploader.accounts.PCloudAccount;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how PCloud builds its requests and reads the pCloud HTTP JSON API
 * responses. The fixtures follow the examples of https://docs.pcloud.com/
 * (methods getdigest, userinfo, uploadfile and getfilepublink, and the
 * error format of the HTTP JSON protocol).
 */
public class PCloudTest {

    private static final String DIGEST =
            "{\"result\": 0, \"expires\": \"Fri, 18 Dec 2026 18:18:35 +0000\","
            + " \"digest\": \"YGtAxbUpI85Zvs7lC7Z62rBwv907TBXhV2L867Hkh\"}";

    private static final String USERINFO_SUCCESS =
            "{\"result\": 0, \"auth\": \"Ec7QkEjFUnzZ7Z8W2YH1qLgxY7gGvTe09AH0i7V3kX\","
            + " \"userid\": 1234, \"email\": \"pcloud@pcloud.com\", \"emailverified\": true,"
            + " \"registered\": \"Mon, 18 Nov 2013 15:32:05 +0000\", \"language\": \"en\","
            + " \"premium\": false, \"usedquota\": 500, \"quota\": 1000}";

    private static final String LOGIN_FAILED = "{\"result\": 2000, \"error\": \"Log in failed.\"}";

    private static final String LOGIN_REQUIRED = "{\"result\": 1000, \"error\": \"Log in required.\"}";

    private static final String UPLOAD_SUCCESS =
            "{\"result\": 0, \"fileids\": [1729212], \"metadata\": [{"
            + "\"ismine\": true, \"id\": \"f1729212\", \"created\": \"Wed, 02 Oct 2013 14:29:11 +0000\","
            + " \"modified\": \"Wed, 02 Oct 2013 14:29:11 +0000\", \"hash\": 10681749967730527559,"
            + " \"isshared\": false, \"isfolder\": false, \"category\": 1, \"parentfolderid\": 0,"
            + " \"icon\": \"image\", \"fileid\": 1729212, \"height\": 600, \"width\": 900,"
            + " \"path\": \"/Simple image.jpg\", \"name\": \"Simple image.jpg\","
            + " \"contenttype\": \"image/jpeg\", \"size\": 73269, \"thumb\": true}]}";

    private static final String UPLOAD_OVER_QUOTA = "{\"result\": 2008, \"error\": \"User is over quota.\"}";

    private static final String PUBLINK_SUCCESS =
            "{\"result\": 0, \"linkid\": 2365234, \"code\": \"XZabcdef\","
            + " \"link\": \"https:\\/\\/my.pcloud.com\\/#page=publink&code=XZabcdef\"}";

    private static final String PUBLINK_EMAIL_NOT_VERIFIED =
            "{\"result\": 2014, \"error\": \"Please verify your email address to preform this action.\"}";

    @Test
    public void testPasswordDigest() {
        //sha1("secret" + sha1("user@example.com") + digest)
        assertEquals("1c521e12ade54519022869fb94e57c062c4c2c60",
                PCloudAccount.passwordDigest("secret", "User@Example.com",
                        "YGtAxbUpI85Zvs7lC7Z62rBwv907TBXhV2L867Hkh"));
    }

    @Test
    public void testParseDigest() {
        assertEquals("YGtAxbUpI85Zvs7lC7Z62rBwv907TBXhV2L867Hkh", PCloudAccount.parseDigest(DIGEST));
        assertNull(PCloudAccount.parseDigest("{\"result\": 4000, \"error\": \"Too many login tries from this IP address.\"}"));
    }

    @Test
    public void testParseUserinfo() {
        assertEquals(0, PCloudAccount.parseResult(USERINFO_SUCCESS));
        assertEquals("Ec7QkEjFUnzZ7Z8W2YH1qLgxY7gGvTe09AH0i7V3kX", PCloudAccount.parseAuth(USERINFO_SUCCESS));
    }

    @Test
    public void testParseUserinfoLoginFailed() {
        assertEquals(PCloudAccount.RESULT_LOGIN_FAILED, PCloudAccount.parseResult(LOGIN_FAILED));
        assertNull(PCloudAccount.parseAuth(LOGIN_FAILED));
        assertEquals("2000: Log in failed.", PCloudAccount.parseError(LOGIN_FAILED));
        assertEquals(-1, PCloudAccount.parseResult("<html>502 Bad Gateway</html>"));
        assertNull(PCloudAccount.parseAuth("<html>502 Bad Gateway</html>"));
    }

    @Test
    public void testParseLocationHost() {
        assertEquals("eapi.pcloud.com", PCloudAccount.parseLocationHost(
                "{\"result\": 2321, \"error\": \"This user is in another location.\","
                + " \"location\": {\"id\": 2, \"api\": \"eapi.pcloud.com\", \"binapi\": \"bineapi.pcloud.com\"}}",
                "api.pcloud.com"));
        assertEquals("eapi.pcloud.com", PCloudAccount.parseLocationHost(
                "{\"result\": 2321, \"location\": {\"id\": 2, \"api\": \"https://eapi.pcloud.com/\"}}",
                "api.pcloud.com"));
        assertEquals("eapi.pcloud.com", PCloudAccount.parseLocationHost(
                "{\"result\": 2321, \"location\": {\"id\": 2, \"binapi\": \"bineapi.pcloud.com\"}}",
                "api.pcloud.com"));
        assertEquals("api.pcloud.com", PCloudAccount.parseLocationHost(
                "{\"result\": 2321, \"location\": {\"id\": 1}}", "eapi.pcloud.com"));
        //No location: fall back to the other region.
        assertEquals("eapi.pcloud.com", PCloudAccount.parseLocationHost("{\"result\": 2321}", "api.pcloud.com"));
        assertEquals("api.pcloud.com", PCloudAccount.parseLocationHost("not json", "eapi.pcloud.com"));
    }

    @Test
    public void testUploadUrls() {
        assertEquals("https://eapi.pcloud.com/uploadfile?auth=a%2Bb%2Fc&folderid=0&nopartial=1&renameifexists=1",
                PCloud.uploadUrl("eapi.pcloud.com", "a+b/c"));
        assertEquals("https://api.pcloud.com/getfilepublink?auth=token&fileid=1729212",
                PCloud.publinkUrl("api.pcloud.com", "token", 1729212L));
    }

    @Test
    public void testParseUploadedFileId() {
        assertEquals(1729212L, PCloud.parseUploadedFileId(UPLOAD_SUCCESS));
        assertEquals(1729212L, PCloud.parseUploadedFileId(
                "{\"result\": 0, \"metadata\": [{\"fileid\": 1729212, \"name\": \"Simple image.jpg\"}]}"));
    }

    @Test
    public void testParseUploadedFileIdOnErrors() {
        assertEquals(-1L, PCloud.parseUploadedFileId(UPLOAD_OVER_QUOTA));
        assertEquals(-1L, PCloud.parseUploadedFileId(LOGIN_REQUIRED));
        assertEquals(-1L, PCloud.parseUploadedFileId("{\"result\": 0, \"fileids\": [], \"metadata\": []}"));
        assertEquals(-1L, PCloud.parseUploadedFileId("not json"));
    }

    @Test
    public void testParsePublicLink() {
        assertEquals("https://my.pcloud.com/#page=publink&code=XZabcdef", PCloud.parsePublicLink(PUBLINK_SUCCESS));
        assertNull(PCloud.parsePublicLink(PUBLINK_EMAIL_NOT_VERIFIED));
        assertNull(PCloud.parsePublicLink(LOGIN_FAILED));
    }
}
