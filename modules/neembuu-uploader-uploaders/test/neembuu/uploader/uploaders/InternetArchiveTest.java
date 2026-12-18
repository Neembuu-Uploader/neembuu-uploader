package neembuu.uploader.uploaders;

import java.util.Random;
import neembuu.uploader.accounts.InternetArchiveAccount;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how InternetArchive builds IA-S3 requests and reads the answers.
 * Rules and examples come from https://archive.org/developers/ias3.html and
 * https://archive.org/developers/metadata-schema/index.html; the error
 * fixtures are the answers IA-S3 gives to requests without valid keys.
 */
public class InternetArchiveTest {

    /** Answer of a PUT without (or with unknown) keys: HTTP 403. */
    private static final String S3_ERROR =
            "<?xml version='1.0' encoding='UTF-8'?>\n"
            + "<Error><Code>InvalidAccessKeyId</Code>"
            + "<Message>The AWS Access Key Id you provided does not exist in our records.</Message>"
            + "<Resource /><RequestId>00000000-0000-0000-0000-000000000000</RequestId></Error>";

    /** Answer of GET https://s3.us.archive.org/?check_auth=1 with unknown keys. */
    private static final String CHECK_AUTH_REJECTED =
            "{\"error\": \"The AWS Access Key Id you provided does not exist in our records.\", "
            + "\"accesskey\": \"EXAMPLEKEY\", \"authorized\": false}";

    /** Same answer with accepted keys (same shape, authorized true). */
    private static final String CHECK_AUTH_ACCEPTED =
            "{\"accesskey\": \"EXAMPLEKEY\", \"authorized\": true}";

    private static final String IDENTIFIER_RULE = "[A-Za-z0-9][A-Za-z0-9._-]{4,99}";

    @Test
    public void testBuildIdentifier() {
        assertEquals("intro-to-k-20240131235959-k3f9",
                InternetArchive.buildIdentifier("intro to k.pdf", "20240131235959-k3f9"));
    }

    @Test
    public void testBuildIdentifierKeepsLegalCharacters() {
        assertEquals("ben-2009-05-09_take.2-20240131235959-k3f9",
                InternetArchive.buildIdentifier("ben-2009-05-09_take.2.avi", "20240131235959-k3f9"));
    }

    @Test
    public void testBuildIdentifierAccentsAndSymbols() {
        assertEquals("Citta-di-Sao-Paulo-1-20240131235959-k3f9",
                InternetArchive.buildIdentifier("Città di São Paulo (1).mp4", "20240131235959-k3f9"));
    }

    @Test
    public void testBuildIdentifierMustStartWithLetterOrDigit() {
        String id = InternetArchive.buildIdentifier("__.hidden file.txt", "20240131235959-k3f9");
        assertEquals("hidden-file-20240131235959-k3f9", id);
        assertTrue(id.matches(IDENTIFIER_RULE));
    }

    @Test
    public void testBuildIdentifierWithoutUsableName() {
        assertEquals("neembuu-upload-20240131235959-k3f9",
                InternetArchive.buildIdentifier("☃☃☃.png", "20240131235959-k3f9"));
        assertEquals("neembuu-upload-20240131235959-k3f9",
                InternetArchive.buildIdentifier("---.zip", "20240131235959-k3f9"));
    }

    @Test
    public void testBuildIdentifierLongName() {
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < 30; i++) {
            name.append("long name ");
        }
        String id = InternetArchive.buildIdentifier(name + ".mkv", "20240131235959-k3f9");
        assertTrue(id, id.length() <= 80);
        assertTrue(id, id.matches(IDENTIFIER_RULE));
        assertFalse(id, id.contains("--"));
    }

    @Test
    public void testUniqueSuffix() {
        //2024-01-31T23:59:59Z
        String suffix = InternetArchive.uniqueSuffix(1706745599000L, new Random(42));
        assertTrue(suffix, suffix.matches("20240131235959-[a-z0-9]{4}"));
        assertEquals(suffix, InternetArchive.uniqueSuffix(1706745599000L, new Random(42)));
    }

    @Test
    public void testMediaTypeAndCollection() {
        assertEquals("movies", InternetArchive.mediaTypeFor("AVI"));
        assertEquals("opensource_movies", InternetArchive.collectionFor("movies"));
        assertEquals("audio", InternetArchive.mediaTypeFor("mp3"));
        assertEquals("opensource_audio", InternetArchive.collectionFor("audio"));
        assertEquals("image", InternetArchive.mediaTypeFor("jpg"));
        assertEquals("opensource_image", InternetArchive.collectionFor("image"));
        assertEquals("texts", InternetArchive.mediaTypeFor("pdf"));
        assertEquals("opensource", InternetArchive.collectionFor("texts"));
        assertEquals("data", InternetArchive.mediaTypeFor("zip"));
        assertEquals("opensource_media", InternetArchive.collectionFor("data"));
    }

    @Test
    public void testMetadataHeaderValue() {
        assertEquals("ben-plays-piano.avi", InternetArchive.metadataHeaderValue("ben-plays-piano.avi"));
        //Example of the IA-S3 documentation
        assertEquals("uri(This%20is%20a%20snowman%20%E2%98%83)",
                InternetArchive.metadataHeaderValue("This is a snowman \u2603"));
    }

    @Test
    public void testUrls() {
        assertEquals("https://s3.us.archive.org/sam-s3-test-08/demo%20intro-to-k.pdf",
                InternetArchive.uploadUrl("sam-s3-test-08", "demo intro-to-k.pdf"));
        assertEquals("https://archive.org/details/sam-s3-test-08",
                InternetArchive.detailsUrl("sam-s3-test-08"));
        assertEquals("https://archive.org/download/sam-s3-test-08/demo-intro-to-k.pdf",
                InternetArchive.downloadUrl("sam-s3-test-08", "demo-intro-to-k.pdf"));
    }

    @Test
    public void testParseError() {
        assertEquals("InvalidAccessKeyId: The AWS Access Key Id you provided does not exist in our records.",
                InternetArchive.parseError(S3_ERROR));
        assertNull(InternetArchive.parseError(""));
        assertNull(InternetArchive.parseError("<html><body>Bad Gateway</body></html>"));
    }

    @Test
    public void testAuthorizationHeader() {
        assertEquals("LOW EXAMPLEKEY:EXAMPLESECRET",
                InternetArchiveAccount.authorizationHeader(" EXAMPLEKEY", "EXAMPLESECRET "));
    }

    @Test
    public void testCheckAuth() {
        assertTrue(InternetArchiveAccount.isAuthorized(CHECK_AUTH_ACCEPTED));
        assertFalse(InternetArchiveAccount.isAuthorized(CHECK_AUTH_REJECTED));
        assertFalse(InternetArchiveAccount.isAuthorized("<html>503</html>"));
        assertEquals("The AWS Access Key Id you provided does not exist in our records.",
                InternetArchiveAccount.checkAuthError(CHECK_AUTH_REJECTED));
        assertEquals("", InternetArchiveAccount.checkAuthError(CHECK_AUTH_ACCEPTED));
    }
}
