package neembuu.uploader.uploaders.api._mega;

import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests of the X-Hashcash proof of work. The threshold formula is the one of
 * the MEGA SDK (src/hashcash.cpp thresholdFromEasiness); the solution was
 * computed with Python's hashlib following the SDK's nonce order.
 */
public class MegaHashcashTest {

    private static final String TOKEN = "9TNqiDFtiE7Rr8Sd_i_m3hZzd6GVTq8tqLm09hRQfK8OlZQzwMEnrQPI2nMvMspq";

    @Test
    public void testThreshold() {
        assertEquals(8L, MegaHashcash.threshold(0));
        assertEquals(24L, MegaHashcash.threshold(1));
        assertEquals(1016L, MegaHashcash.threshold(63));
        assertEquals(1024L, MegaHashcash.threshold(64));
        assertEquals(131072L, MegaHashcash.threshold(128));
        assertEquals(16777216L, MegaHashcash.threshold(192));
        assertEquals(1090519040L, MegaHashcash.threshold(224));
        assertEquals(2130706432L, MegaHashcash.threshold(255));
    }

    @Test
    public void testParse() {
        MegaHashcash h = MegaHashcash.parse("1:224:1734567890:" + TOKEN);
        assertNotNull(h);
        assertEquals(224, h.getEasiness());
        assertEquals(TOKEN, h.getToken());
        assertNull(MegaHashcash.parse(null));
        assertNull(MegaHashcash.parse("2:224:1734567890:" + TOKEN));
        assertNull(MegaHashcash.parse("1:256:1734567890:" + TOKEN));
        assertNull(MegaHashcash.parse("1:224:" + TOKEN));
        assertNull("the token must be 48 bytes", MegaHashcash.parse("1:224:1734567890:AAAA"));
    }

    @Test
    public void testSolve() {
        // Nonces 0, 1, 2 hash to 6ccf8115, a56b684e, 984ff80d (> threshold
        // 0x41000000); nonce 3 hashes to 0c58a412.
        MegaHashcash h = MegaHashcash.parse("1:224:1734567890:" + TOKEN);
        assertEquals("1:" + TOKEN + ":AAAAAw", h.solve(System.currentTimeMillis() + 60000));
    }

    @Test
    public void testSolveGivesUp() {
        MegaHashcash h = MegaHashcash.parse("1:0:1734567890:" + TOKEN);
        assertNull(h.solve(System.currentTimeMillis() - 1));
    }
}
