package neembuu.uploader.uploaders;

import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how Litterbox checks files before uploading and reads the plain text
 * answer of https://litterbox.catbox.moe/resources/internals/api.php.
 */
public class LitterboxTest {

    @Test
    public void testParseFileUrl() {
        assertEquals("https://litter.catbox.moe/abc123.png", Litterbox.parseFileUrl("https://litter.catbox.moe/abc123.png"));
    }

    @Test
    public void testParseFileUrlTrimsWhitespace() {
        assertEquals("https://litter.catbox.moe/abc123.zip", Litterbox.parseFileUrl("  https://litter.catbox.moe/abc123.zip\r\n"));
    }

    /**
     * The real answer of the API to a request without reqtype (HTTP 412).
     */
    @Test
    public void testParseFileUrlReturnsNullOnErrorMessage() {
        assertNull(Litterbox.parseFileUrl("No request type given."));
    }

    @Test
    public void testParseFileUrlReturnsNullOnEmptyResponse() {
        assertNull(Litterbox.parseFileUrl(""));
        assertNull(Litterbox.parseFileUrl(null));
    }

    @Test
    public void testDefaultTimeIsAccepted() {
        assertEquals("72h", Litterbox.DEFAULT_TIME);
        assertTrue(Litterbox.isValidTime(Litterbox.DEFAULT_TIME));
    }

    /**
     * Allowed values from https://litterbox.catbox.moe/tools.php: 1h, 12h, 24h and 72h.
     */
    @Test
    public void testIsValidTime() {
        assertTrue(Litterbox.isValidTime("1h"));
        assertTrue(Litterbox.isValidTime("12h"));
        assertTrue(Litterbox.isValidTime("24h"));
        assertTrue(Litterbox.isValidTime("72h"));
        assertFalse(Litterbox.isValidTime("1w"));
        assertFalse(Litterbox.isValidTime("3d"));
        assertFalse(Litterbox.isValidTime(""));
        assertFalse(Litterbox.isValidTime(null));
    }

    /**
     * Banned types from https://litterbox.catbox.moe/faq.php: .exe, .scr, .cpl, .doc*, .jar.
     */
    @Test
    public void testIsAllowedFileName() {
        assertTrue(Litterbox.isAllowedFileName("cutie.png"));
        assertTrue(Litterbox.isAllowedFileName("archive.tar.gz"));
        assertFalse(Litterbox.isAllowedFileName("setup.exe"));
        assertFalse(Litterbox.isAllowedFileName("screen.scr"));
        assertFalse(Litterbox.isAllowedFileName("panel.cpl"));
        assertFalse(Litterbox.isAllowedFileName("letter.DOCX"));
        assertFalse(Litterbox.isAllowedFileName("app.jar"));
    }

    @Test
    public void testMaxFileSize() {
        assertEquals(1000L * 1024 * 1024, Litterbox.MAX_FILE_SIZE);
    }
}
