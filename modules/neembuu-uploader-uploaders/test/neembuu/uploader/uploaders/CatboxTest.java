package neembuu.uploader.uploaders;

import neembuu.uploader.accounts.CatboxAccount;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how Catbox checks files before uploading and reads the plain text
 * answer of https://catbox.moe/user/api.php.
 */
public class CatboxTest {

    @Test
    public void testParseFileUrl() {
        assertEquals("https://files.catbox.moe/174bac.jpg", Catbox.parseFileUrl("https://files.catbox.moe/174bac.jpg"));
    }

    @Test
    public void testParseFileUrlTrimsWhitespace() {
        assertEquals("https://files.catbox.moe/8ce67f.zip", Catbox.parseFileUrl("https://files.catbox.moe/8ce67f.zip\n"));
    }

    /**
     * Errors are plain text messages, e.g. the real answer of the API to a
     * request without reqtype (HTTP 412).
     */
    @Test
    public void testParseFileUrlReturnsNullOnErrorMessage() {
        assertNull(Catbox.parseFileUrl("No request type given."));
    }

    @Test
    public void testParseFileUrlReturnsNullOnEmptyResponse() {
        assertNull(Catbox.parseFileUrl(""));
        assertNull(Catbox.parseFileUrl(null));
    }

    @Test
    public void testParseFileUrlReturnsNullOnHtmlPage() {
        assertNull(Catbox.parseFileUrl("<html><body>502 Bad Gateway https://catbox.moe/</body></html>"));
    }

    @Test
    public void testParseFileUrlReturnsNullOnOtherHost() {
        assertNull(Catbox.parseFileUrl("https://example.com/174bac.jpg"));
    }

    /**
     * Banned types from https://catbox.moe/faq.php: .exe, .scr, .cpl, .doc*, .jar.
     */
    @Test
    public void testIsAllowedFileName() {
        assertTrue(Catbox.isAllowedFileName("cutie.png"));
        assertTrue(Catbox.isAllowedFileName("archive.zip"));
        assertTrue(Catbox.isAllowedFileName("notes.txt"));
        assertTrue(Catbox.isAllowedFileName("document.pdf"));
        assertFalse(Catbox.isAllowedFileName("setup.exe"));
        assertFalse(Catbox.isAllowedFileName("SETUP.EXE"));
        assertFalse(Catbox.isAllowedFileName("screen.scr"));
        assertFalse(Catbox.isAllowedFileName("panel.cpl"));
        assertFalse(Catbox.isAllowedFileName("letter.doc"));
        assertFalse(Catbox.isAllowedFileName("letter.docx"));
        assertFalse(Catbox.isAllowedFileName("macro.docm"));
        assertFalse(Catbox.isAllowedFileName("app.jar"));
    }

    @Test
    public void testMaxFileSizeFor() {
        assertEquals(200L * 1024 * 1024, Catbox.maxFileSizeFor("video.webm"));
        assertEquals(20L * 1024 * 1024, Catbox.maxFileSizeFor("animation.gif"));
        assertEquals(20L * 1024 * 1024, Catbox.maxFileSizeFor("ANIMATION.GIF"));
    }

    @Test
    public void testIsValidUserhash() {
        assertTrue(CatboxAccount.isValidUserhash("1a2b3c4d5e6f7a8b9c0d1e2f3"));
        assertTrue(CatboxAccount.isValidUserhash(" 1a2b3c4d5e6f7a8b9c0d1e2f3 "));
        assertFalse(CatboxAccount.isValidUserhash(""));
        assertFalse(CatboxAccount.isValidUserhash(null));
        assertFalse(CatboxAccount.isValidUserhash("not a userhash"));
    }
}
