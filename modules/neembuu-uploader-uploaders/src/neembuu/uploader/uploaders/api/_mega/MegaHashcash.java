/*
 * Copyright (C) 2026 Neembuu Uploader contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package neembuu.uploader.uploaders.api._mega;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * The proof of work the MEGA API may ask for: it answers a request with
 * HTTP 402 and an {@code X-Hashcash: 1:<easiness>:<time>:<token>} header,
 * and the client repeats the request with
 * {@code X-Hashcash: 1:<token>:<base64url 4 byte nonce>}.
 * <p>
 * A nonce is valid when the first 32 bits (big-endian) of
 * SHA-256(nonce || token repeated 262144 times) are at most the threshold
 * derived from the easiness. Follows the MEGA SDK (src/hashcash.cpp) and
 * go-mega (hashcash.go).
 *
 * @author Neembuu Uploader contributors
 */
public final class MegaHashcash {

    private static final int TOKEN_BYTES = 48;
    private static final int REPEAT = 262144;

    private final String token;
    private final int easiness;

    private MegaHashcash(String token, int easiness) {
        this.token = token;
        this.easiness = easiness;
    }

    /**
     * Parse the X-Hashcash challenge header.
     * @param header the header value
     * @return the challenge, or null if the header is not a valid version 1 challenge
     */
    public static MegaHashcash parse(String header) {
        if (header == null) {
            return null;
        }
        String[] parts = header.trim().split(":");
        if (parts.length != 4 || !"1".equals(parts[0])) {
            return null;
        }
        int e;
        try {
            e = Integer.parseInt(parts[1]);
        } catch (NumberFormatException ex) {
            return null;
        }
        if (e < 0 || e > 255) {
            return null;
        }
        try {
            if (MegaCrypto.base64UrlDecode(parts[3]).length != TOKEN_BYTES) {
                return null;
            }
        } catch (IllegalArgumentException ex) {
            return null;
        }
        return new MegaHashcash(parts[3], e);
    }

    public String getToken() {
        return token;
    }

    public int getEasiness() {
        return easiness;
    }

    /**
     * @param easiness the easiness, 0-255
     * @return the threshold, as an unsigned 32-bit value
     */
    public static long threshold(int easiness) {
        return ((long) (((easiness & 63) << 1) + 1)) << ((easiness >> 6) * 7 + 3);
    }

    /**
     * Search the nonces 0, 1, 2, ... for a valid one.
     * @param deadline give up after this time (System.currentTimeMillis())
     * @return the value of the answer header, or null if none was found in time
     */
    public String solve(long deadline) {
        byte[] tokenBytes = MegaCrypto.base64UrlDecode(token);
        byte[] area = new byte[TOKEN_BYTES * REPEAT];
        for (int i = 0; i < REPEAT; i++) {
            System.arraycopy(tokenBytes, 0, area, i * TOKEN_BYTES, TOKEN_BYTES);
        }
        long limit = threshold(easiness);
        MessageDigest sha;
        try {
            sha = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
        byte[] nonce = new byte[4];
        for (long n = 0; n <= 0xFFFFFFFFL; n++) {
            if (System.currentTimeMillis() > deadline) {
                return null;
            }
            nonce[0] = (byte) (n >>> 24);
            nonce[1] = (byte) (n >>> 16);
            nonce[2] = (byte) (n >>> 8);
            nonce[3] = (byte) n;
            sha.update(nonce);
            byte[] h = sha.digest(area);
            long first = ((h[0] & 0xFFL) << 24) | ((h[1] & 0xFFL) << 16) | ((h[2] & 0xFFL) << 8) | (h[3] & 0xFFL);
            if (first <= limit) {
                return "1:" + token + ":" + MegaCrypto.base64UrlEncode(nonce);
            }
        }
        return null;
    }
}
