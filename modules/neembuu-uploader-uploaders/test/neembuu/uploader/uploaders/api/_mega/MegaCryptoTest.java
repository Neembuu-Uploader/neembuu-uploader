package neembuu.uploader.uploaders.api._mega;

import java.math.BigInteger;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Known-answer tests of the MEGA login and attribute crypto.
 * <p>
 * Unless stated otherwise the expected values were computed with an
 * independent Python implementation (pure-Python AES checked against the
 * FIPS-197 C.1 vector and the openssl command line tool, hashlib for
 * PBKDF2), written from the MEGA webclient/SDK algorithms: prepare_key /
 * MegaClient::pw_key, stringhash / stringhash64, PBKDF2-HMAC-SHA512 (login2),
 * checktsid, AsymmCipher::decrypt, enc_attr.
 */
public class MegaCryptoTest {

    static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }

    static String toHex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) {
            sb.append(String.format("%02x", x & 0xFF));
        }
        return sb.toString();
    }

    @Test
    public void testBase64UrlA32() {
        // The initial key of prepare_key, as MEGA's a32_to_base64 encodes it.
        assertEquals("k8Rn432wx6TRvj-BAVLLVg",
                MegaCrypto.a32ToBase64(new int[]{0x93C467E3, 0x7DB0C7A4, 0xD1BE3F81, 0x0152CB56}));
        assertArrayEquals(new int[]{0x93C467E3, 0x7DB0C7A4, 0xD1BE3F81, 0x0152CB56},
                MegaCrypto.base64ToA32("k8Rn432wx6TRvj-BAVLLVg"));
    }

    @Test
    public void testBase64UrlAllBytes() {
        byte[] all = new byte[256];
        for (int i = 0; i < 256; i++) {
            all[i] = (byte) i;
        }
        // Python: base64.urlsafe_b64encode(bytes(range(256))).rstrip(b'=')
        String expected = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8gISIjJCUmJygpKissLS4vMDEyMzQ1Njc4OTo7PD0-P0BBQkNERUZH"
                + "SElKS0xNTk9QUVJTVFVWV1hZWltcXV5fYGFiY2RlZmdoaWprbG1ub3BxcnN0dXZ3eHl6e3x9fn-AgYKDhIWGh4iJiouMjY6P"
                + "kJGSk5SVlpeYmZqbnJ2en6ChoqOkpaanqKmqq6ytrq-wsbKztLW2t7i5uru8vb6_wMHCw8TFxsfIycrLzM3Oz9DR0tPU1dbX"
                + "2Nna29zd3t_g4eLj5OXm5-jp6uvs7e7v8PHy8_T19vf4-fr7_P3-_w";
        assertEquals(expected, MegaCrypto.base64UrlEncode(all));
        assertArrayEquals(all, MegaCrypto.base64UrlDecode(expected));
    }

    @Test
    public void testBase64UrlPaddingAndAlphabet() {
        assertEquals("", MegaCrypto.base64UrlEncode(new byte[0]));
        assertEquals("Zg", MegaCrypto.base64UrlEncode("f".getBytes()));
        assertEquals("Zm8", MegaCrypto.base64UrlEncode("fo".getBytes()));
        assertEquals("Zm9v", MegaCrypto.base64UrlEncode("foo".getBytes()));
        assertArrayEquals("fo".getBytes(), MegaCrypto.base64UrlDecode("Zm8="));
        assertArrayEquals(new byte[]{(byte) 0xfb, (byte) 0xff}, MegaCrypto.base64UrlDecode("-_8"));
        assertArrayEquals(new byte[]{(byte) 0xfb, (byte) 0xff}, MegaCrypto.base64UrlDecode("+/8"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testBase64UrlRejectsGarbage() {
        MegaCrypto.base64UrlDecode("ab*d");
    }

    @Test
    public void testA32PadsWithZeros() {
        assertArrayEquals(new int[]{0x61626364, 0x65000000}, MegaCrypto.bytesToA32("abcde".getBytes()));
    }

    @Test
    public void testPrepareKeyV1() {
        assertEquals("640339725e6ebd13a25f0052129f7cb1", toHex(MegaCrypto.prepareKeyV1("password")));
        // More than 16 characters: two AES keys per round.
        assertEquals("0dae0708d7fd8ae54741e2f4fb3f3f70",
                toHex(MegaCrypto.prepareKeyV1("Neembuu Uploader test password 1234")));
        // Non-ASCII: UTF-16 code units packed like JavaScript's str_to_a32.
        assertEquals("61df8f2d05d2e327fcb2f64b511caf14",
                toHex(MegaCrypto.prepareKeyV1("p\u00e4ssw\u00f6rd\u20ac")));
    }

    @Test
    public void testUserHashV1() {
        assertEquals("Kxqo2nReFbo", MegaCrypto.userHashV1("Test.User@Example.com",
                hex("640339725e6ebd13a25f0052129f7cb1")));
        assertEquals("rVov0aX24nI", MegaCrypto.userHashV1("test.user@example.com",
                hex("0dae0708d7fd8ae54741e2f4fb3f3f70")));
        assertEquals("8mj-6dj0fTI", MegaCrypto.userHashV1("test.user@example.com",
                hex("61df8f2d05d2e327fcb2f64b511caf14")));
    }

    @Test
    public void testPbkdf2HmacSha512PublishedVector() {
        // Widely published PBKDF2-HMAC-SHA512 vector (P="password", S="salt",
        // c=1, dkLen=64); also what Python's hashlib.pbkdf2_hmac returns.
        assertEquals("867f70cf1ade02cff3752599a3a53dc4af34c7a669815ae5d513554e1c8cf252"
                + "c02d470a285a0501bad999bfe943c08f050235d7d68b1da55e63f73b60a57fce",
                toHex(MegaCrypto.pbkdf2HmacSha512("password".getBytes(), "salt".getBytes(), 1, 64)));
    }

    @Test
    public void testPbkdf2HmacSha512MultiBlock() {
        // hashlib.pbkdf2_hmac('sha512', b'password', b'salt', 2, 100)
        assertEquals("e1d9c16aa681708a45f5c7c4e215ceb66e011a2e9f0040713f18aefdb866d53cf76cab2868a39b9f7840edce4fef5a82"
                + "be67335c77a6068e04112754f27ccf4e473e311ad827b68945f4e2dddb204c78e40e2495141e411cd272d020640d673cd34aa29f",
                toHex(MegaCrypto.pbkdf2HmacSha512("password".getBytes(), "salt".getBytes(), 2, 100)));
    }

    @Test
    public void testDeriveKeyV2() {
        byte[] salt = MegaCrypto.base64UrlDecode("gIt0dz-s7unbUdJXgaAI386zM5MwlJnmx5pt6djlAfM");
        byte[] dk = MegaCrypto.deriveKeyV2("password", salt);
        assertEquals("ffe2ab248a092062f9e6b20875c28136", toHex(java.util.Arrays.copyOf(dk, 16)));
        assertEquals("6K-y0fRxJrhaWY61iqHuSw", MegaCrypto.base64UrlEncode(java.util.Arrays.copyOfRange(dk, 16, 32)));
        byte[] dk2 = MegaCrypto.deriveKeyV2("p\u00e4ssw\u00f6rd\u20ac", salt);
        assertEquals("75afedc42e35f5f1788b958bde31f00b", toHex(java.util.Arrays.copyOf(dk2, 16)));
        assertEquals("ReqOMqy6zbAY222iMDsqtA", MegaCrypto.base64UrlEncode(java.util.Arrays.copyOfRange(dk2, 16, 32)));
    }

    static final byte[] PASSWORD_KEY = hex("00112233445566778899aabbccddeeff");
    static final byte[] MASTER_KEY = hex("0f1e2d3c4b5a69788796a5b4c3d2e1f0");
    static final String ENCRYPTED_MASTER_KEY = "jn3jBl5La_DEeNhjcr94tQ";
    static final String TSID = "UKUe0GCCUnendl-GMGcxglVTRVJIQU5ETEUhAl1lBOUo9PCf5LV6Z27K0Q";
    /** A 1024-bit RSA key (p, q from openssl prime), MPIs p q d u, encrypted with MASTER_KEY. */
    static final String PRIVK = "IHwh3yTSHQegEFln4En-MTAdQwNNmgJSS6AYU0cuQITfqsTydRqpRPPk0wzPQcE5_LjLZL4Zy7QX1bGEUO95D8O-6XMfNoJcfGtVkT7-Af-EBAEE8ndupvQeAj-9Lt1Xqf_Vl3d-p2hHsUabtdbTqqY-TQnMa286y9bSokjYaEG5rro1Uo_ZO1SGdEYdBu4Gv4Fsa1gscdHQkaDOJGZ2OteoKUCENgD_RvKUnIIc1bh4WjejDID2Ze9TEr28ePyDZuX7W-OWbDHIMYXoNsCHsQSx48xpVQ9OrfE8LewJhKFQ4hAoHyl4bsHRXAsikPMfC6l-cbeKWxo3V3Qg1zI7hRje73-xMkcKuiYIXtZAV1s6bZBan0AwFJmCwWk-tcH9NXLIh9x4f3jYaoiYU3T1_XOMiNRHg39QX_N3PXZH1f0PYswQV2OORcGicX3PWJ07";
    static final String SID_A = "WjUuoNSWahJ8yGsYFk7HsOkx6pe97n7AqoFbUZ1jXyBlMDEyMzQ1Njc4OQ";
    static final String CSID_A = "A_44Up2HWO3n9EKLQnGYHqy1b4X86DRD_yx0wSQrouTx9skGdRgq8InpdDGphHKro_xDoKvv9WgMSICpPBUqquz1Xso0NZ0ia0Pg_B58WPIzmeNfvGYxlT-epqpRNFcPrOCO2RQ_82aM9USfvcVXVGpDnJDX-jTE1eenDq_aepbGXw";
    static final String SID_Z = "ALuJODxiRq-wcbqpSEhAzBI2MjFEXVgHPQGClW4O_B-3YWJjZGVmZ2hpag";
    static final String CSID_Z = "A_sHG29M1KPhqBculMA86Dm7hnytx-_NlmIoUqaaWZGspXiVJ5l39yYyJ2UZAJ9RX-VGu5jFjxjORYaqEFKBAJDpgQnbqnCIa1-d219d877AmvfznySkYmzOrH7eF289Mv2cgo0dXJGuRHSx6BoH_s-093i_Y-OgkqGRCjICo1J_lA";

    @Test
    public void testDecryptMasterKey() {
        assertArrayEquals(MASTER_KEY, MegaCrypto.decryptMasterKey(ENCRYPTED_MASTER_KEY, PASSWORD_KEY));
    }

    @Test
    public void testSessionIdFromTsid() {
        assertEquals(TSID, MegaCrypto.sessionIdFromTsid(TSID, MASTER_KEY));
        assertNull("a wrong master key fails the check", MegaCrypto.sessionIdFromTsid(TSID, PASSWORD_KEY));
    }

    @Test
    public void testSessionIdFromCsid() {
        // csid = MPI(sid || filler ^ e mod n), the plain text being
        // len(p)+len(q)-2 bytes long; the session id is its first 43 bytes.
        assertEquals(SID_A, MegaCrypto.sessionIdFromCsid(CSID_A, PRIVK, MASTER_KEY));
    }

    @Test
    public void testSessionIdFromCsidWithLeadingZeroByte() {
        // A session id starting with 0x00: the plain text must be read
        // padded to its full length (SDK), not with leading zeros dropped.
        assertEquals(SID_Z, MegaCrypto.sessionIdFromCsid(CSID_Z, PRIVK, MASTER_KEY));
    }

    @Test
    public void testReadMpi() {
        int[] pos = {0};
        byte[] data = {0x00, 0x09, 0x01, (byte) 0xff, 0x00, 0x01, 0x01};
        assertEquals(BigInteger.valueOf(0x1ff), MegaCrypto.readMpi(data, pos));
        assertEquals(4, pos[0]);
        assertEquals(BigInteger.ONE, MegaCrypto.readMpi(data, pos));
        assertEquals(7, pos[0]);
    }

    @Test
    public void testJsonQuoteLikeJsonStringify() {
        assertEquals("\"a\\\"b\\\\c\\n\\u0001\u00fc\u20ac/\"", MegaCrypto.jsonQuote("a\"b\\c\n\u0001\u00fc\u20ac/"));
    }

    @Test
    public void testEncryptAttributes() {
        byte[] fileKey = MegaCrypto.a32ToBytes(new int[]{0x01234567, 0x89ABCDEF, 0xFEDCBA98, 0x76543210});
        // AES-CBC(zero IV) of 'MEGA{"n":"a.txt"}' zero padded to 32 bytes.
        assertEquals("lARJ-YazWjpmjFiSD4wFis-6J81diYMMqxJZEao82oU", MegaCrypto.encryptAttributes("a.txt", fileKey));
        assertEquals("nZmFnZZi_J_i491mnmBks-2L1XIchfhB5m_uJUJ4_zS9Xvab0Ord4ggjlk_jS0uV",
                MegaCrypto.encryptAttributes("test file \u00fc \"q\".txt", fileKey));
    }
}
