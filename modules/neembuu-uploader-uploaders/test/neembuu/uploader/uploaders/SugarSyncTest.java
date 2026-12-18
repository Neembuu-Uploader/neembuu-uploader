package neembuu.uploader.uploaders;

import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how SugarSync reads the SugarSync Platform API responses.
 * The fixtures come from the API reference at
 * https://www1.sugarsync.com/developer/api/method/get-user-info/ and
 * https://www1.sugarsync.com/developer/api/method/create-file/.
 */
public class SugarSyncTest {

    private static final String USER_XML =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<user>\n"
            + "  <username>user@example.com</username>\n"
            + "  <nickname>jsmith</nickname>\n"
            + "  <quota>\n"
            + "    <limit>2000000000</limit>\n"
            + "    <usage>345000000</usage>\n"
            + "  </quota>\n"
            + "  <workspaces>https://api.sugarsync.com/user/566494/workspaces/contents</workspaces>\n"
            + "  <syncfolders>https://api.sugarsync.com/566494/folders/contents</syncfolders>\n"
            + "  <deleted>https://api.sugarsync.com/folder/:sc:566494:9</deleted>\n"
            + "  <magicBriefcase>https://api.sugarsync.com/folder/:sc:566494:2</magicBriefcase>\n"
            + "  <webArchive>https://api.sugarsync.com/folder/:sc:566494:1</webArchive>\n"
            + "  <mobilePhotos>https://api.sugarsync.com/folder/:sc:566494:3</mobilePhotos>\n"
            + "  <maximumPublicLinkSize>25</maximumPublicLinkSize>\n"
            + "</user>";

    @Test
    public void testFindMagicBriefcaseUrl() {
        assertEquals("https://api.sugarsync.com/folder/:sc:566494:2",
                SugarSync.findMagicBriefcaseUrl(USER_XML));
    }

    @Test
    public void testFindMagicBriefcaseUrlMissing() {
        String xml = USER_XML.replace(
                "  <magicBriefcase>https://api.sugarsync.com/folder/:sc:566494:2</magicBriefcase>\n", "");
        assertNull(SugarSync.findMagicBriefcaseUrl(xml));
    }

    /**
     * The 401 page returned for a bad or expired token is HTML, not user XML.
     */
    @Test
    public void testFindMagicBriefcaseUrlOnErrorPage() {
        String html = "<html><head><title>Status page</title></head>"
                + "<body><h3>invalid token</h3></body></html>";
        assertNull(SugarSync.findMagicBriefcaseUrl(html));
    }

    @Test
    public void testFindMagicBriefcaseUrlUnclosed() {
        assertNull(SugarSync.findMagicBriefcaseUrl("<user><magicBriefcase>https://api.sugarsync.com/folder/:sc:1:2"));
    }

    @Test
    public void testBuildCreateFileRequest() {
        assertEquals("<?xml version=\"1.0\" encoding=\"UTF-8\" ?>"
                + "<file>"
                + "<displayName>Winter2012.jpg</displayName>"
                + "<mediaType>jpg file</mediaType>"
                + "</file>",
                SugarSync.buildCreateFileRequest("Winter2012.jpg", "jpg"));
    }

    @Test
    public void testFileDataUrl() {
        assertEquals("https://api.sugarsync.com/file/:sc:566494:190_137264710/data",
                SugarSync.fileDataUrl("https://api.sugarsync.com/file/:sc:566494:190_137264710"));
    }
}
