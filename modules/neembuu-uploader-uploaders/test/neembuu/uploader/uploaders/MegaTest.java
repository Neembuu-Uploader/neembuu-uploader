package neembuu.uploader.uploaders;

import java.security.MessageDigest;
import java.util.List;
import neembuu.uploader.uploaders.api._mega.MegaCrypto;
import neembuu.uploader.uploaders.api._mega.MegaFileEncryptor;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Runs the offline part of a Mega upload, as Mega.run() does it, on a
 * deterministic 300000 byte file (two chunks: 128 KiB and the rest) with a
 * fixed upload key, and checks every value sent to MEGA against a known
 * answer. The expected values were computed with an independent Python
 * implementation (pure-Python AES checked against FIPS-197 and openssl; the
 * cipher text was also checked against `openssl enc -aes-128-ctr`).
 */
public class MegaTest {

    private static final int[] UPLOAD_KEY = {0x01234567, 0x89ABCDEF, 0xFEDCBA98, 0x76543210, 0x0BADF00D, 0xDEADBEEF};
    private static final byte[] MASTER_KEY = hex("0f1e2d3c4b5a69788796a5b4c3d2e1f0");

    private static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }

    private static String toHex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) {
            sb.append(String.format("%02x", x & 0xFF));
        }
        return sb.toString();
    }

    private static byte[] testFile() {
        byte[] data = new byte[300000];
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) ((i * 31 + 7) ^ (i >> 8));
        }
        return data;
    }

    @Test
    public void testEncryptTwoChunkFile() throws Exception {
        byte[] data = testFile();
        List<long[]> chunks = MegaFileEncryptor.chunks(data.length);
        assertEquals(2, chunks.size());
        assertArrayEquals(new long[]{0, 131072}, chunks.get(0));
        assertArrayEquals(new long[]{131072, 168928}, chunks.get(1));

        MegaFileEncryptor encryptor = new MegaFileEncryptor(UPLOAD_KEY);
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[MegaFileEncryptor.chunkLength(8)];
        for (long[] chunk : chunks) {
            System.arraycopy(data, (int) chunk[0], buffer, 0, (int) chunk[1]);
            byte[] cipherText = encryptor.encryptChunk(chunk[0], buffer, (int) chunk[1]);
            assertEquals(chunk[1], cipherText.length);
            sha.update(cipherText);
        }
        assertEquals("ebbaf5e618924070d25f323ce9f404e97d048e982aa1664cada6dd6bb160b3fb", toHex(sha.digest()));

        // File MAC b044e24d d3490b8d d30411d9 60076bea, condensed.
        assertArrayEquals(new int[]{0x630de9c0, 0xb3037a33}, encryptor.metaMac());
        assertEquals("Co61alcGcwCd0VNYxVdIIwut8A3erb7vYw3pwLMDejM", MegaCrypto.a32ToBase64(encryptor.nodeKey()));
        assertEquals("V8dlex2JgFf7mksc2Ej7lh-ngwWWJO5ml2BHv2o2cVk", encryptor.encryptedNodeKey(MASTER_KEY));
        assertEquals("nZmFnZZi_J_i491mnmBks-2L1XIchfhB5m_uJUJ4_zS9Xvab0Ord4ggjlk_jS0uV",
                MegaCrypto.encryptAttributes("test file \u00fc \"q\".txt", encryptor.getFileKey()));
        assertEquals("https://mega.nz/file/XyZ12345#Co61alcGcwCd0VNYxVdIIwut8A3erb7vYw3pwLMDejM",
                MegaFileEncryptor.publicLink("XyZ12345", encryptor.nodeKey()));
    }

    @Test
    public void testChunkMacsOfTwoChunkFile() {
        byte[] data = testFile();
        byte[] key = MegaCrypto.a32ToBytes(new int[]{UPLOAD_KEY[0], UPLOAD_KEY[1], UPLOAD_KEY[2], UPLOAD_KEY[3]});
        byte[] nonce = MegaCrypto.a32ToBytes(new int[]{UPLOAD_KEY[4], UPLOAD_KEY[5]});
        byte[] second = new byte[168928];
        System.arraycopy(data, 131072, second, 0, second.length);
        assertEquals("835900eec3ba27622d9645838f228497", toHex(MegaFileEncryptor.chunkMac(key, nonce, data, 131072)));
        assertEquals("efd3106ad2308870e807cc3112eed236", toHex(MegaFileEncryptor.chunkMac(key, nonce, second, 168928)));
    }

    @Test
    public void testDecryptingTheNodeKeyGivesTheUploadKeyBack() {
        // What a downloader does with the link key: key words 0-3 are the
        // AES key xor (nonce || meta MAC), words 4-5 the nonce.
        int[] k = MegaCrypto.base64ToA32("Co61alcGcwCd0VNYxVdIIwut8A3erb7vYw3pwLMDejM");
        assertArrayEquals(new int[]{UPLOAD_KEY[0], UPLOAD_KEY[1], UPLOAD_KEY[2], UPLOAD_KEY[3], UPLOAD_KEY[4], UPLOAD_KEY[5]},
                new int[]{k[0] ^ k[4], k[1] ^ k[5], k[2] ^ k[6], k[3] ^ k[7], k[4], k[5]});
    }
}
