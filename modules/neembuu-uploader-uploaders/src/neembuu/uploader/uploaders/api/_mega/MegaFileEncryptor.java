/*
 * Copyright (C) 2026 Neembuu Uploader contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package neembuu.uploader.uploaders.api._mega;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import javax.crypto.Cipher;

/**
 * Encrypts a file for a MEGA upload, chunk by chunk, and builds the node key
 * and the public link key once all chunks are done.
 * <p>
 * An upload key is six random 32-bit words: words 0-3 are the AES-128 key,
 * words 4-5 the 8 byte CTR nonce. Chunk {@code i} (1-based) is
 * {@code i * 128 KiB} long up to 1 MiB, then every chunk is 1 MiB
 * (SDK ChunkedHash::chunkfloor, go-mega getChunkSizes). Each chunk is
 * encrypted with AES-CTR, counter block = nonce || big-endian (position / 16),
 * and authenticated with a CBC-MAC of the zero-padded plain text, IV =
 * nonce || nonce. The chunk MACs are folded with a zero-IV CBC-MAC into the
 * file MAC, condensed to the 8 byte meta MAC (SDK chunkmac_map::macsmac,
 * go-mega Upload.Finish).
 * <p>
 * Chunks must be passed in order and each one exactly once.
 *
 * @author Neembuu Uploader contributors
 */
public final class MegaFileEncryptor {

    private static final int SEGMENT = 128 * 1024;
    private static final int MAX_CHUNK = 1024 * 1024;

    private final int[] uploadKey;
    private final byte[] key;
    private final byte[] nonce;
    private final Cipher ecb;
    private final byte[] fileMac = new byte[16];
    private long nextPosition = 0;

    /**
     * @param uploadKey the six word upload key
     */
    public MegaFileEncryptor(int[] uploadKey) {
        if (uploadKey.length != 6) {
            throw new IllegalArgumentException("The upload key has 6 words");
        }
        this.uploadKey = uploadKey.clone();
        this.key = MegaCrypto.a32ToBytes(new int[]{uploadKey[0], uploadKey[1], uploadKey[2], uploadKey[3]});
        this.nonce = MegaCrypto.a32ToBytes(new int[]{uploadKey[4], uploadKey[5]});
        this.ecb = MegaCrypto.ecbEncryptor(key);
    }

    /**
     * @param random the random source
     * @return a new random upload key
     */
    public static int[] randomUploadKey(SecureRandom random) {
        int[] k = new int[6];
        for (int i = 0; i < k.length; i++) {
            k[i] = random.nextInt();
        }
        return k;
    }

    /**
     * @return the 16 byte AES key of the file, used for the attributes too
     */
    public byte[] getFileKey() {
        return key.clone();
    }

    /**
     * @param index the 0-based chunk index
     * @return the full length of that chunk
     */
    public static int chunkLength(int index) {
        return index < 8 ? (index + 1) * SEGMENT : MAX_CHUNK;
    }

    /**
     * @param size the file size
     * @return the {position, length} pairs of the chunks of a file; none for
     * an empty file
     */
    public static List<long[]> chunks(long size) {
        List<long[]> out = new ArrayList<long[]>();
        long pos = 0;
        for (int i = 0; pos < size; i++) {
            long len = Math.min(chunkLength(i), size - pos);
            out.add(new long[]{pos, len});
            pos += len;
        }
        return out;
    }

    /**
     * Encrypt the next chunk and fold its MAC into the file MAC.
     * @param position the position of the chunk in the file
     * @param plain the buffer holding the plain text
     * @param length the chunk length
     * @return the cipher text, {@code length} bytes
     */
    public byte[] encryptChunk(long position, byte[] plain, int length) {
        if (position != nextPosition) {
            throw new IllegalStateException("Chunk at " + position + ", expected " + nextPosition);
        }
        byte[] mac = chunkMac(key, nonce, plain, length);
        byte[] out = ctr(key, nonce, position, plain, length);
        for (int i = 0; i < 16; i++) {
            fileMac[i] ^= mac[i];
        }
        try {
            ecb.doFinal(fileMac, 0, 16, fileMac, 0);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
        nextPosition = position + length;
        return out;
    }

    /**
     * AES-128-CTR as MEGA uses it.
     * @param key the 16 byte key
     * @param nonce the 8 byte nonce
     * @param position the position of the data in the file, a multiple of 16
     * @param data the data
     * @param length the number of bytes of data to process
     * @return the transformed bytes
     */
    public static byte[] ctr(byte[] key, byte[] nonce, long position, byte[] data, int length) {
        if ((position & 15) != 0) {
            throw new IllegalArgumentException("Position must be a multiple of 16");
        }
        byte[] iv = new byte[16];
        System.arraycopy(nonce, 0, iv, 0, 8);
        long block = position >>> 4;
        for (int i = 0; i < 8; i++) {
            iv[15 - i] = (byte) (block >>> (8 * i));
        }
        Cipher c = MegaCrypto.aes("AES/CTR/NoPadding", Cipher.ENCRYPT_MODE, key, iv);
        try {
            return c.doFinal(data, 0, length);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /**
     * The MAC of one chunk: CBC-MAC of the zero-padded plain text under the
     * file key, IV = nonce || nonce.
     * @param key the 16 byte key
     * @param nonce the 8 byte nonce
     * @param data the plain text
     * @param length the chunk length
     * @return the 16 byte chunk MAC
     */
    public static byte[] chunkMac(byte[] key, byte[] nonce, byte[] data, int length) {
        byte[] iv = new byte[16];
        System.arraycopy(nonce, 0, iv, 0, 8);
        System.arraycopy(nonce, 0, iv, 8, 8);
        if (length == 0) {
            return iv;
        }
        Cipher c = MegaCrypto.aes("AES/CBC/NoPadding", Cipher.ENCRYPT_MODE, key, iv);
        int whole = length & ~15;
        try {
            byte[] last = new byte[16];
            if (whole > 0) {
                byte[] out = c.update(data, 0, whole);
                if (out != null && out.length >= 16) {
                    System.arraycopy(out, out.length - 16, last, 0, 16);
                }
            }
            if (whole < length) {
                byte[] tail = new byte[16];
                System.arraycopy(data, whole, tail, 0, length - whole);
                last = c.doFinal(tail);
            } else {
                c.doFinal();
            }
            return last;
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /**
     * @return the 8 byte meta MAC as two words: file MAC words (0 xor 1, 2 xor 3)
     */
    public int[] metaMac() {
        int[] m = MegaCrypto.bytesToA32(fileMac);
        return new int[]{m[0] ^ m[1], m[2] ^ m[3]};
    }

    /**
     * The 8 word node key: (key xor (nonce || metaMac)) || nonce || metaMac.
     * Encrypted with the master key it is the "k" of the new node; in clear
     * it is the key part of the public link.
     * @return the node key
     */
    public int[] nodeKey() {
        int[] meta = metaMac();
        return new int[]{
            uploadKey[0] ^ uploadKey[4], uploadKey[1] ^ uploadKey[5],
            uploadKey[2] ^ meta[0], uploadKey[3] ^ meta[1],
            uploadKey[4], uploadKey[5], meta[0], meta[1]};
    }

    /**
     * @param masterKey the account master key
     * @return the node key encrypted with the master key, base64url
     */
    public String encryptedNodeKey(byte[] masterKey) {
        return MegaCrypto.base64UrlEncode(MegaCrypto.aesEcbEncrypt(masterKey, MegaCrypto.a32ToBytes(nodeKey())));
    }

    /**
     * @param publicHandle the handle returned by the "l" command
     * @param nodeKey the 8 word node key
     * @return the public download link
     */
    public static String publicLink(String publicHandle, int[] nodeKey) {
        return "https://mega.nz/file/" + publicHandle + "#" + MegaCrypto.a32ToBase64(nodeKey);
    }
}
