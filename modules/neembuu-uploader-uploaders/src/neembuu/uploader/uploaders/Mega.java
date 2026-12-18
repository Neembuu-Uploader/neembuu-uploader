/*
 * Copyright (C) 2026 Neembuu Uploader contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package neembuu.uploader.uploaders;

import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.SecureRandom;
import java.util.logging.Level;
import neembuu.uploader.accounts.MegaAccount;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.interfaces.Account;
import neembuu.uploader.interfaces.UploadStatus;
import neembuu.uploader.interfaces.Uploader;
import neembuu.uploader.interfaces.UploaderAccountNecessary;
import neembuu.uploader.interfaces.abstractimpl.AbstractUploader;
import neembuu.uploader.uploaders.api._mega.MegaApi;
import neembuu.uploader.uploaders.api._mega.MegaApiException;
import neembuu.uploader.uploaders.api._mega.MegaChunkEntity;
import neembuu.uploader.uploaders.api._mega.MegaCrypto;
import neembuu.uploader.uploaders.api._mega.MegaFileEncryptor;
import neembuu.uploader.uploaders.api._mega.MegaSession;
import neembuu.uploader.uploaders.common.CommonUploaderTasks;
import neembuu.uploader.utils.NULogger;
import org.apache.http.client.HttpClient;
import shashaank.smallmodule.SmallModule;

/**
 * Uploads to MEGA (mega.nz). The file is encrypted on this computer chunk by
 * chunk (AES-128-CTR with chunk MACs), uploaded to the storage URL given by
 * the API, then added to the Cloud Drive root and exported as a public link
 * that carries the file key: https://mega.nz/file/&lt;handle&gt;#&lt;key&gt;.
 * The protocol is described in the classes of
 * {@code neembuu.uploader.uploaders.api._mega}.
 *
 * @author Neembuu Uploader contributors
 */
@SmallModule(
    exports={Mega.class,MegaAccount.class},
    interfaces={Uploader.class,Account.class},
    name="Mega.nz"
)
public class Mega extends AbstractUploader implements UploaderAccountNecessary {

    private static final int CHUNK_RETRIES = 3;

    MegaAccount megaAccount = (MegaAccount) getAccountsProvider().getAccount("Mega.nz");

    private final HttpClient httpclient = NUHttpClient.getHttpClient();

    /* Progress of the bytes sent so far. */
    private long totalBytes;
    private long committedBytes;
    private long chunkBytes;
    private long speedWindowStart;
    private long speedWindowBytes;

    public Mega() {
        host = "Mega.nz";
        downURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        delURL = UploadStatus.NA.getLocaleSpecificString();
        maxFileSizeLimit = Long.MAX_VALUE; // only the account quota limits uploads
        if (megaAccount.loginsuccessful) {
            host = megaAccount.username + " | Mega.nz";
        }
    }

    @Override
    public void run() {
        try {
            MegaSession session = megaAccount.getSession();
            if (!megaAccount.loginsuccessful || session == null) {
                host = "Mega.nz";
                uploadInvalid();
                return;
            }
            host = megaAccount.username + " | Mega.nz";

            uploadInitialising();
            MegaApi api = new MegaApi(httpclient, session.getSessionId());
            String root = session.getRootHandle();
            if (root == null) {
                root = api.fetchRootHandle();
                session.setRootHandle(root);
            }
            long size = file.length();
            String uploadUrl = api.requestUploadUrl(size);

            MegaFileEncryptor encryptor = new MegaFileEncryptor(
                    MegaFileEncryptor.randomUploadKey(new SecureRandom()));
            uploading();
            String token = uploadChunks(api, uploadUrl, encryptor, size);
            if (token == null) {
                throw new IOException("The MEGA upload server returned no completion token");
            }

            gettingLink();
            String attributes = MegaCrypto.encryptAttributes(file.getName(), encryptor.getFileKey());
            String nodeHandle = api.putFile(root, token, attributes,
                    encryptor.encryptedNodeKey(session.getMasterKey()));
            String publicHandle = api.exportNode(nodeHandle);
            downURL = MegaFileEncryptor.publicLink(publicHandle, encryptor.nodeKey());
            NULogger.getLogger().log(Level.INFO, "MEGA download link: {0}", downURL);
            uploadFinished();
        } catch (MegaApiException ex) {
            NULogger.getLogger().log(Level.WARNING, "MEGA upload failed: {0}", ex.getMessage());
            uploadFailed();
        } catch (Exception ex) {
            NULogger.getLogger().log(Level.SEVERE, "MEGA upload failed", ex);
            uploadFailed();
        }
    }

    /**
     * Read, encrypt and POST the file chunk by chunk.
     * @return the completion token
     */
    private String uploadChunks(MegaApi api, String uploadUrl, MegaFileEncryptor encryptor, long size)
            throws IOException, MegaApiException {
        totalBytes = Math.max(size, 1);
        committedBytes = 0;
        speedWindowStart = System.currentTimeMillis();
        speedWindowBytes = 0;
        MegaChunkEntity.Progress progress = new MegaChunkEntity.Progress() {
            @Override
            public void sent(int bytes) {
                onSent(bytes);
            }
        };
        if (size == 0) {
            // An empty file is still one (empty) request, which returns the token.
            return postWithRetries(api, uploadUrl, 0, new byte[0], progress);
        }
        String token = null;
        byte[] plain = new byte[MegaFileEncryptor.chunkLength(8)];
        InputStream in = new BufferedInputStream(new FileInputStream(file));
        try {
            long position = 0;
            for (int index = 0; position < size; index++) {
                int length = (int) Math.min(MegaFileEncryptor.chunkLength(index), size - position);
                readFully(in, plain, length);
                byte[] cipherText = encryptor.encryptChunk(position, plain, length);
                String answer = postWithRetries(api, uploadUrl, position, cipherText, progress);
                position += length;
                committedBytes = position;
                if (answer != null) {
                    if (position != size) {
                        throw new IOException("Completion token received before the last chunk");
                    }
                    token = answer;
                }
            }
        } finally {
            in.close();
        }
        return token;
    }

    private String postWithRetries(MegaApi api, String uploadUrl, long position, byte[] cipherText,
            MegaChunkEntity.Progress progress) throws IOException, MegaApiException {
        IOException last = null;
        for (int attempt = 0; attempt < CHUNK_RETRIES; attempt++) {
            chunkBytes = 0;
            try {
                return api.uploadChunk(uploadUrl, position, cipherText, progress);
            } catch (IOException ex) {
                last = ex;
                NULogger.getLogger().log(Level.INFO, "MEGA chunk at {0} failed, retrying: {1}",
                        new Object[]{position, ex.getMessage()});
                try {
                    Thread.sleep(1000L << attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted");
                }
            }
        }
        throw last;
    }

    private void onSent(int bytes) {
        chunkBytes += bytes;
        long done = Math.min(committedBytes + chunkBytes, totalBytes);
        uploadProgress.set((int) (done * 100 / totalBytes));
        speedWindowBytes += bytes;
        long now = System.currentTimeMillis();
        if (now - speedWindowStart >= 1000) {
            speed.setLength(0);
            speed.append(CommonUploaderTasks.getSpeed(speedWindowBytes * 1000 / (now - speedWindowStart)));
            speedWindowStart = now;
            speedWindowBytes = 0;
        }
    }

    private static void readFully(InputStream in, byte[] buffer, int length) throws IOException {
        int off = 0;
        while (off < length) {
            int n = in.read(buffer, off, length - off);
            if (n < 0) {
                throw new EOFException("The file became shorter during the upload");
            }
            off += n;
        }
    }
}
