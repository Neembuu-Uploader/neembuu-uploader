/*
 * Copyright (C) 2026 Neembuu Uploader contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package neembuu.uploader.uploaders.api._mega;

import java.io.UnsupportedEncodingException;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Locale;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The cryptographic building blocks of the MEGA API: base64url, the "a32"
 * representation of keys, the password key derivations (account versions 1
 * and 2), the master key and session id decryption at login, and node
 * attribute encryption.
 * <p>
 * The algorithms follow the MEGA C++ SDK (github.com/meganz/sdk,
 * src/megaclient.cpp, src/crypto/cryptopp.cpp, src/commands.cpp) and the
 * rclone MEGA backend library (github.com/t3rm1n4l/go-mega, utils.go).
 * Only {@code javax.crypto} primitives available on Java 7 are used.
 *
 * @author Neembuu Uploader contributors
 */
public final class MegaCrypto {

    /** Length in bytes of a MEGA session id (SDK: MegaClient::SIDLEN). */
    public static final int SID_LENGTH = 43;

    /** PBKDF2 iterations used by version 2 accounts. */
    public static final int V2_PBKDF2_ITERATIONS = 100000;

    private static final int[] V1_INITIAL_KEY = {0x93C467E3, 0x7DB0C7A4, 0xD1BE3F81, 0x0152CB56};

    private static final char[] B64URL =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".toCharArray();

    private MegaCrypto() {
    }

    // ------------------------------------------------------------------
    // Encodings
    // ------------------------------------------------------------------

    /**
     * Encode bytes as unpadded base64url, the encoding MEGA uses everywhere.
     * @param data the bytes
     * @return the base64url text, without '=' padding
     */
    public static String base64UrlEncode(byte[] data) {
        StringBuilder sb = new StringBuilder((data.length * 4 + 2) / 3);
        int i = 0;
        while (i + 3 <= data.length) {
            int v = ((data[i] & 0xFF) << 16) | ((data[i + 1] & 0xFF) << 8) | (data[i + 2] & 0xFF);
            sb.append(B64URL[v >>> 18]).append(B64URL[(v >>> 12) & 63])
                    .append(B64URL[(v >>> 6) & 63]).append(B64URL[v & 63]);
            i += 3;
        }
        int rest = data.length - i;
        if (rest == 1) {
            int v = (data[i] & 0xFF) << 16;
            sb.append(B64URL[v >>> 18]).append(B64URL[(v >>> 12) & 63]);
        } else if (rest == 2) {
            int v = ((data[i] & 0xFF) << 16) | ((data[i + 1] & 0xFF) << 8);
            sb.append(B64URL[v >>> 18]).append(B64URL[(v >>> 12) & 63]).append(B64URL[(v >>> 6) & 63]);
        }
        return sb.toString();
    }

    /**
     * Decode base64url text. Standard base64 characters ('+', '/') and
     * trailing '=' padding are accepted too, as the MEGA clients do.
     * @param text the encoded text
     * @return the decoded bytes
     * @throws IllegalArgumentException if the text is not base64
     */
    public static byte[] base64UrlDecode(String text) {
        String s = text.trim();
        while (s.endsWith("=")) {
            s = s.substring(0, s.length() - 1);
        }
        if (s.length() % 4 == 1) {
            throw new IllegalArgumentException("Invalid base64url length: " + text);
        }
        byte[] out = new byte[s.length() * 3 / 4];
        int acc = 0;
        int bits = 0;
        int o = 0;
        for (int i = 0; i < s.length(); i++) {
            acc = (acc << 6) | decodeChar(s.charAt(i));
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out[o++] = (byte) (acc >>> bits);
                acc &= (1 << bits) - 1;
            }
        }
        return out;
    }

    private static int decodeChar(char c) {
        if (c >= 'A' && c <= 'Z') {
            return c - 'A';
        }
        if (c >= 'a' && c <= 'z') {
            return c - 'a' + 26;
        }
        if (c >= '0' && c <= '9') {
            return c - '0' + 52;
        }
        if (c == '-' || c == '+') {
            return 62;
        }
        if (c == '_' || c == '/') {
            return 63;
        }
        throw new IllegalArgumentException("Invalid base64url character: " + c);
    }

    /**
     * Convert bytes to big-endian 32-bit words, padding the last word with zeros.
     * @param data the bytes
     * @return the words
     */
    public static int[] bytesToA32(byte[] data) {
        int[] out = new int[(data.length + 3) / 4];
        for (int i = 0; i < data.length; i++) {
            out[i >> 2] |= (data[i] & 0xFF) << (24 - (i & 3) * 8);
        }
        return out;
    }

    /**
     * Convert 32-bit words to big-endian bytes.
     * @param words the words
     * @return the bytes
     */
    public static byte[] a32ToBytes(int[] words) {
        byte[] out = new byte[words.length * 4];
        for (int i = 0; i < words.length; i++) {
            out[4 * i] = (byte) (words[i] >>> 24);
            out[4 * i + 1] = (byte) (words[i] >>> 16);
            out[4 * i + 2] = (byte) (words[i] >>> 8);
            out[4 * i + 3] = (byte) words[i];
        }
        return out;
    }

    /**
     * @param words the words
     * @return the words as big-endian bytes, base64url encoded
     */
    public static String a32ToBase64(int[] words) {
        return base64UrlEncode(a32ToBytes(words));
    }

    /**
     * @param text base64url text
     * @return the decoded bytes as big-endian words
     */
    public static int[] base64ToA32(String text) {
        return bytesToA32(base64UrlDecode(text));
    }

    /**
     * Quote a string as JSON the way JavaScript's JSON.stringify does: only
     * '"', '\\' and control characters are escaped, everything else is kept.
     * @param s the string
     * @return the JSON string literal, with quotes
     */
    public static String jsonQuote(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 2);
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\b':
                    sb.append("\\b");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (UnsupportedEncodingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    // ------------------------------------------------------------------
    // AES
    // ------------------------------------------------------------------

    /**
     * @param key a 16 byte key
     * @return an AES-128 ECB cipher ready to encrypt
     */
    public static Cipher ecbEncryptor(byte[] key) {
        return aes("AES/ECB/NoPadding", Cipher.ENCRYPT_MODE, key, null);
    }

    static Cipher aes(String transformation, int mode, byte[] key, byte[] iv) {
        try {
            Cipher c = Cipher.getInstance(transformation);
            if (iv == null) {
                c.init(mode, new SecretKeySpec(key, "AES"));
            } else {
                c.init(mode, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
            }
            return c;
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("AES is not available", ex);
        }
    }

    static byte[] run(Cipher c, byte[] data) {
        try {
            return c.doFinal(data);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /**
     * AES-128-ECB encryption of whole blocks (MEGA's encrypt_key).
     * @param key the 16 byte key
     * @param data the data, a multiple of 16 bytes
     * @return the encrypted data
     */
    public static byte[] aesEcbEncrypt(byte[] key, byte[] data) {
        return run(aes("AES/ECB/NoPadding", Cipher.ENCRYPT_MODE, key, null), data);
    }

    /**
     * AES-128-ECB decryption of whole blocks (MEGA's decrypt_key).
     * @param key the 16 byte key
     * @param data the data, a multiple of 16 bytes
     * @return the decrypted data
     */
    public static byte[] aesEcbDecrypt(byte[] key, byte[] data) {
        return run(aes("AES/ECB/NoPadding", Cipher.DECRYPT_MODE, key, null), data);
    }

    /**
     * AES-128-CBC encryption without padding.
     * @param key the 16 byte key
     * @param iv the 16 byte IV
     * @param data the data, a multiple of 16 bytes
     * @return the encrypted data
     */
    public static byte[] aesCbcEncrypt(byte[] key, byte[] iv, byte[] data) {
        return run(aes("AES/CBC/NoPadding", Cipher.ENCRYPT_MODE, key, iv), data);
    }

    static byte[] zeroPad16(byte[] data) {
        int padded = (data.length + 15) & ~15;
        return padded == data.length ? data : Arrays.copyOf(data, padded);
    }

    // ------------------------------------------------------------------
    // Login key derivation
    // ------------------------------------------------------------------

    /**
     * The password key of a version 1 account (webclient prepare_key_pw,
     * SDK MegaClient::pw_key). The password is packed like JavaScript's
     * str_to_a32 does with UTF-16 code units (SDK utf8_to_a32forjs): for
     * ASCII passwords this is just the bytes of the password.
     * @param password the account password
     * @return the 16 byte password key
     */
    public static byte[] prepareKeyV1(String password) {
        int[] a32 = new int[(password.length() + 3) >> 2];
        for (int i = 0; i < password.length(); i++) {
            a32[i >> 2] |= password.charAt(i) << (24 - (i & 3) * 8);
        }
        int keys = (a32.length + 3) / 4;
        Cipher[] ciphers = new Cipher[keys];
        for (int k = 0; k < keys; k++) {
            int[] key = new int[4];
            for (int i = 0; i < 4 && 4 * k + i < a32.length; i++) {
                key[i] = a32[4 * k + i];
            }
            ciphers[k] = ecbEncryptor(a32ToBytes(key));
        }
        byte[] pkey = a32ToBytes(V1_INITIAL_KEY);
        try {
            for (int r = 0; r < 0x10000; r++) {
                for (int k = 0; k < keys; k++) {
                    ciphers[k].doFinal(pkey, 0, 16, pkey, 0);
                }
            }
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
        return pkey;
    }

    /**
     * The "uh" login parameter of a version 1 account (webclient stringhash,
     * SDK MegaClient::stringhash64): an AES hash of the lowercase e-mail.
     * @param email the account e-mail address
     * @param passwordKey the key returned by {@link #prepareKeyV1(String)}
     * @return the 8 byte hash, base64url encoded
     */
    public static String userHashV1(String email, byte[] passwordKey) {
        int[] s32 = bytesToA32(utf8(email.toLowerCase(Locale.ROOT)));
        int[] h32 = new int[4];
        for (int i = 0; i < s32.length; i++) {
            h32[i & 3] ^= s32[i];
        }
        byte[] h = a32ToBytes(h32);
        Cipher c = ecbEncryptor(passwordKey);
        try {
            for (int r = 0; r < 0x4000; r++) {
                c.doFinal(h, 0, 16, h, 0);
            }
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
        int[] out = bytesToA32(h);
        return a32ToBase64(new int[]{out[0], out[2]});
    }

    /**
     * PBKDF2 (RFC 2898) with HMAC-SHA512, written against javax.crypto.Mac
     * because PBKDF2WithHmacSHA512 is missing from Java 7.
     * @param password the password bytes
     * @param salt the salt
     * @param iterations the iteration count
     * @param length the number of bytes to derive
     * @return the derived key
     */
    public static byte[] pbkdf2HmacSha512(byte[] password, byte[] salt, int iterations, int length) {
        try {
            Mac mac = Mac.getInstance("HmacSHA512");
            // SecretKeySpec refuses an empty key; a single zero byte is the
            // same HMAC key, because HMAC pads keys with zeros.
            mac.init(new SecretKeySpec(password.length == 0 ? new byte[1] : password, "HmacSHA512"));
            int hLen = mac.getMacLength();
            byte[] out = new byte[length];
            int blocks = (length + hLen - 1) / hLen;
            for (int b = 1; b <= blocks; b++) {
                mac.update(salt);
                mac.update(new byte[]{(byte) (b >>> 24), (byte) (b >>> 16), (byte) (b >>> 8), (byte) b});
                byte[] u = mac.doFinal();
                byte[] t = u.clone();
                for (int i = 1; i < iterations; i++) {
                    u = mac.doFinal(u);
                    for (int j = 0; j < t.length; j++) {
                        t[j] ^= u[j];
                    }
                }
                int off = (b - 1) * hLen;
                System.arraycopy(t, 0, out, off, Math.min(hLen, length - off));
            }
            return out;
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HmacSHA512 is not available", ex);
        }
    }

    /**
     * The key material of a version 2 account: PBKDF2-HMAC-SHA512 of the
     * UTF-8 password with the salt from the "us0" prelogin, 100000
     * iterations, 32 bytes (SDK MegaClient::login2, go-mega login).
     * Bytes 0-15 are the password key, bytes 16-31 the "uh" login parameter.
     * @param password the account password
     * @param salt the decoded "s" value of the prelogin response
     * @return the 32 derived bytes
     */
    public static byte[] deriveKeyV2(String password, byte[] salt) {
        return pbkdf2HmacSha512(utf8(password), salt, V2_PBKDF2_ITERATIONS, 32);
    }

    // ------------------------------------------------------------------
    // Login response
    // ------------------------------------------------------------------

    /**
     * Decrypt the account master key ("k" of the login response).
     * @param encryptedKey the base64url "k" value
     * @param passwordKey the password key
     * @return the 16 byte master key
     */
    public static byte[] decryptMasterKey(String encryptedKey, byte[] passwordKey) {
        byte[] k = base64UrlDecode(encryptedKey);
        if (k.length != 16) {
            throw new IllegalArgumentException("Unexpected master key length " + k.length);
        }
        return aesEcbDecrypt(passwordKey, k);
    }

    /**
     * Check a temporary session id ("tsid", returned for accounts without an
     * RSA key pair): its first 16 bytes encrypted with the master key must
     * equal its last 16 bytes (SDK MegaClient::checktsid).
     * @param tsid the base64url tsid
     * @param masterKey the master key
     * @return the session id, or null if the check fails (wrong password)
     */
    public static String sessionIdFromTsid(String tsid, byte[] masterKey) {
        byte[] t = base64UrlDecode(tsid);
        if (t.length != SID_LENGTH) {
            return null;
        }
        byte[] first = aesEcbEncrypt(masterKey, Arrays.copyOf(t, 16));
        byte[] last = Arrays.copyOfRange(t, t.length - 16, t.length);
        return MessageDigest.isEqual(first, last) ? base64UrlEncode(t) : null;
    }

    /**
     * Decrypt the session id of an account with an RSA key pair: "privk" is
     * the RSA private key encrypted with the master key (AES-ECB) and made of
     * the multi-precision integers p, q, d, u; "csid" is the RSA-encrypted
     * session id. As in the SDK (AsymmCipher::decrypt) the plain text is
     * read as a big-endian number padded to len(p)+len(q)-2 bytes and the
     * session id is its first 43 bytes.
     * @param csid the base64url "csid" value
     * @param privk the base64url "privk" value
     * @param masterKey the master key
     * @return the base64url session id
     */
    public static String sessionIdFromCsid(String csid, String privk, byte[] masterKey) {
        byte[] key = aesEcbDecrypt(masterKey, zeroPad16(base64UrlDecode(privk)));
        int[] pos = {0};
        BigInteger p = readMpi(key, pos);
        BigInteger q = readMpi(key, pos);
        BigInteger d = readMpi(key, pos);
        if (p.signum() == 0 || q.signum() == 0 || d.signum() == 0) {
            throw new IllegalArgumentException("Invalid RSA private key");
        }
        BigInteger m = readMpi(base64UrlDecode(csid), new int[]{0});
        BigInteger plain = m.modPow(d, p.multiply(q));
        int length = byteCount(p) + byteCount(q) - 2;
        byte[] raw = unsigned(plain);
        if (raw.length > length) {
            length = raw.length;
        }
        if (length < SID_LENGTH) {
            throw new IllegalArgumentException("RSA key too short for a session id");
        }
        byte[] padded = new byte[length];
        System.arraycopy(raw, 0, padded, length - raw.length, raw.length);
        return base64UrlEncode(Arrays.copyOf(padded, SID_LENGTH));
    }

    /**
     * Read a MEGA multi-precision integer: a 2 byte big-endian bit length
     * followed by the big-endian bytes.
     * @param data the buffer
     * @param pos the read position, advanced past the integer
     * @return the integer
     */
    static BigInteger readMpi(byte[] data, int[] pos) {
        int p = pos[0];
        if (p + 2 > data.length) {
            throw new IllegalArgumentException("Truncated MPI");
        }
        int bits = ((data[p] & 0xFF) << 8) | (data[p + 1] & 0xFF);
        int len = (bits + 7) >> 3;
        if (p + 2 + len > data.length) {
            throw new IllegalArgumentException("Truncated MPI");
        }
        pos[0] = p + 2 + len;
        return new BigInteger(1, Arrays.copyOfRange(data, p + 2, p + 2 + len));
    }

    private static int byteCount(BigInteger n) {
        return (n.bitLength() + 7) / 8;
    }

    private static byte[] unsigned(BigInteger n) {
        byte[] b = n.toByteArray();
        if (b.length > 1 && b[0] == 0) {
            return Arrays.copyOfRange(b, 1, b.length);
        }
        return b;
    }

    // ------------------------------------------------------------------
    // Node attributes
    // ------------------------------------------------------------------

    /**
     * Encrypt the attributes of a new file node: "MEGA" followed by the JSON
     * {"n":name}, padded with zeros to 16 bytes and encrypted with AES-CBC
     * and a zero IV under the first 16 bytes of the file key
     * (webclient enc_attr, go-mega encryptAttr).
     * @param name the file name
     * @param fileKey the 16 byte AES key of the file
     * @return the base64url attribute string
     */
    public static String encryptAttributes(String name, byte[] fileKey) {
        byte[] plain = zeroPad16(utf8("MEGA{\"n\":" + jsonQuote(name) + "}"));
        return base64UrlEncode(aesCbcEncrypt(fileKey, new byte[16], plain));
    }
}
