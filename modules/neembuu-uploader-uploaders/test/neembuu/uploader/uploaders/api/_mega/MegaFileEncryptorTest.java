package neembuu.uploader.uploaders.api._mega;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;
import static neembuu.uploader.uploaders.api._mega.MegaCryptoTest.hex;
import static neembuu.uploader.uploaders.api._mega.MegaCryptoTest.toHex;

/**
 * Known-answer tests of the MEGA file encryption: chunk boundaries, AES-CTR,
 * chunk MACs, the file/meta MAC, the node key and the link.
 */
public class MegaFileEncryptorTest {

    private static final long K = 1024;

    /* ---- Chunk boundaries: the cases of go-mega utils_test.go TestGetChunkSizes ---- */

    private static void assertChunks(long size, long[]... expected) {
        List<long[]> got = MegaFileEncryptor.chunks(size);
        assertEquals("number of chunks for " + size, expected.length, got.size());
        for (int i = 0; i < expected.length; i++) {
            assertArrayEquals("chunk " + i + " for " + size, expected[i], got.get(i));
        }
    }

    private static long[] c(long position, long size) {
        return new long[]{position, size};
    }

    @Test
    public void testChunksSmall() {
        assertChunks(0);
        assertChunks(1, c(0, 1));
        assertChunks(128 * K - 1, c(0, 128 * K - 1));
        assertChunks(128 * K, c(0, 128 * K));
        assertChunks(128 * K + 1, c(0, 128 * K), c(128 * K, 1));
        assertChunks(384 * K - 1, c(0, 128 * K), c(128 * K, 256 * K - 1));
        assertChunks(384 * K, c(0, 128 * K), c(128 * K, 256 * K));
        assertChunks(384 * K + 1, c(0, 128 * K), c(128 * K, 256 * K), c(384 * K, 1));
    }

    @Test
    public void testChunksGrowTo1MiB() {
        assertChunks(5 * K * K,
                c(0, 128 * K), c(128 * K, 256 * K), c(384 * K, 384 * K), c(768 * K, 512 * K),
                c(1280 * K, 640 * K), c(1920 * K, 768 * K), c(2688 * K, 896 * K), c(3584 * K, 1024 * K),
                c(4608 * K, 512 * K));
        assertChunks(10 * K * K,
                c(0, 128 * K), c(128 * K, 256 * K), c(384 * K, 384 * K), c(768 * K, 512 * K),
                c(1280 * K, 640 * K), c(1920 * K, 768 * K), c(2688 * K, 896 * K), c(3584 * K, 1024 * K),
                c(4608 * K, 1024 * K), c(5632 * K, 1024 * K), c(6656 * K, 1024 * K), c(7680 * K, 1024 * K),
                c(8704 * K, 1024 * K), c(9728 * K, 512 * K));
    }

    @Test
    public void testChunksOfLargeFile() {
        // 5 GiB: positions beyond 2^32 stay exact.
        List<long[]> chunks = MegaFileEncryptor.chunks(5L << 30);
        long[] last = chunks.get(chunks.size() - 1);
        assertEquals(5L << 30, last[0] + last[1]);
        assertEquals(8 + 5116, chunks.size()); // 4.5 MiB in 8 chunks, then 5115.5 MiB in 1 MiB chunks
        assertEquals(512 * K, last[1]);
    }

    /* ---- AES-CTR + chunk MAC: MEGA SDK tests/unit/Crypto_test.cpp, CtrCrypt_RegressionVectors ---- */

    /** SDK key 0f 0e ... 00. */
    private static final byte[] SDK_KEY = hex("0f0e0d0c0b0a09080706050403020100");
    /** SDK ctriv 0x0102030405060708 as the SDK stores it in memory (little-endian). */
    private static final byte[] SDK_NONCE = hex("0807060504030201");

    @Test
    public void testSdkVectorSingleBlock() {
        byte[] pt = hex("00112233445566778899aabbccddeeff");
        assertEquals("74715294cd039cc2db115c360582c4cc", toHex(MegaFileEncryptor.ctr(SDK_KEY, SDK_NONCE, 0, pt, 16)));
        assertEquals("f4bb477dbf92cff2dea959da9fd4f4c2", toHex(MegaFileEncryptor.chunkMac(SDK_KEY, SDK_NONCE, pt, 16)));
    }

    @Test
    public void testSdkVectorThreeBlocks() {
        byte[] pt = new byte[48];
        for (int i = 0; i < pt.length; i++) {
            pt[i] = (byte) i;
        }
        assertEquals("746172a48d53fcb25b81fc86c552243c685504c065519247340d5fbfe7166da6"
                + "41c8efc824a89f7d798403b5a6ed9bd4", toHex(MegaFileEncryptor.ctr(SDK_KEY, SDK_NONCE, 0, pt, 48)));
        assertEquals("a9166e2f3109f0cbea56d338bedbf895", toHex(MegaFileEncryptor.chunkMac(SDK_KEY, SDK_NONCE, pt, 48)));
    }

    @Test
    public void testSdkVectorNonZeroPosition() {
        byte[] pt = hex("deadbeefcafebabe0123456789abcdef");
        assertEquals("15f9b7dbbf87d8630a28b29350fef268", toHex(MegaFileEncryptor.ctr(SDK_KEY, SDK_NONCE, 64, pt, 16)));
        assertEquals("b9c5e482138daac609d53c5395843f71", toHex(MegaFileEncryptor.chunkMac(SDK_KEY, SDK_NONCE, pt, 16)));
    }

    @Test
    public void testSdkVectorUnalignedLength() {
        byte[] pt = new byte[32]; // larger buffer: only the first 20 bytes count
        for (int i = 0; i < 20; i++) {
            pt[i] = (byte) (0xF0 + i);
        }
        pt[25] = 0x55;
        assertEquals("849182547da30c42ab710c7635a2d4cc784514d0", toHex(MegaFileEncryptor.ctr(SDK_KEY, SDK_NONCE, 0, pt, 20)));
        assertEquals("52df319796737495c02d27f5fb80e1bd", toHex(MegaFileEncryptor.chunkMac(SDK_KEY, SDK_NONCE, pt, 20)));
    }

    /* ---- Vectors from the independent Python implementation (see MegaCryptoTest) ---- */

    static final int[] UPLOAD_KEY = {0x01234567, 0x89ABCDEF, 0xFEDCBA98, 0x76543210, 0x0BADF00D, 0xDEADBEEF};

    @Test
    public void testShortChunks() {
        byte[] key = MegaCrypto.a32ToBytes(new int[]{UPLOAD_KEY[0], UPLOAD_KEY[1], UPLOAD_KEY[2], UPLOAD_KEY[3]});
        byte[] nonce = MegaCrypto.a32ToBytes(new int[]{UPLOAD_KEY[4], UPLOAD_KEY[5]});
        byte[] pt = new byte[17];
        for (int i = 0; i < pt.length; i++) {
            pt[i] = (byte) i;
        }
        assertEquals("f608930c28d4b0eec14160d846964701", toHex(MegaFileEncryptor.chunkMac(key, nonce, pt, 1)));
        assertEquals("13", toHex(MegaFileEncryptor.ctr(key, nonce, 0, pt, 1)));
        assertEquals("231f2df40681a14afc0ebac18f802fe4", toHex(MegaFileEncryptor.chunkMac(key, nonce, pt, 15)));
        assertEquals("b2ce2ced656086595eda63b6f0e99b17", toHex(MegaFileEncryptor.chunkMac(key, nonce, pt, 16)));
        assertEquals("f36934d9290b3410e68a88dbd115e597", toHex(MegaFileEncryptor.chunkMac(key, nonce, pt, 17)));
        assertEquals("133822a76d35eabb6f2ab94226f5ff60c3", toHex(MegaFileEncryptor.ctr(key, nonce, 0, pt, 17)));
    }

    @Test
    public void testEmptyFileHasZeroMetaMac() {
        // No chunks: the MAC of MACs stays zero (SDK chunkmac_map::macsmac,
        // webclient condenseMacs), so the meta MAC is 0, 0.
        MegaFileEncryptor e = new MegaFileEncryptor(UPLOAD_KEY);
        assertArrayEquals(new int[]{0, 0}, e.metaMac());
        assertArrayEquals(new int[]{UPLOAD_KEY[0] ^ UPLOAD_KEY[4], UPLOAD_KEY[1] ^ UPLOAD_KEY[5],
            UPLOAD_KEY[2], UPLOAD_KEY[3], UPLOAD_KEY[4], UPLOAD_KEY[5], 0, 0}, e.nodeKey());
    }

    @Test(expected = IllegalStateException.class)
    public void testChunksMustBeInOrder() {
        MegaFileEncryptor e = new MegaFileEncryptor(UPLOAD_KEY);
        e.encryptChunk(128 * K, new byte[16], 16);
    }

    @Test
    public void testPublicLink() {
        assertEquals("https://mega.nz/file/AbCdEfGh#Co61alcGcwCd0VNYxVdIIwut8A3erb7vYw3pwLMDejM",
                MegaFileEncryptor.publicLink("AbCdEfGh",
                        MegaCrypto.base64ToA32("Co61alcGcwCd0VNYxVdIIwut8A3erb7vYw3pwLMDejM")));
    }
}
