/*
 * Copyright (C) 2026 Neembuu Uploader contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package neembuu.uploader.uploaders.api._mega;

/**
 * A logged in MEGA session: the session id sent with every API request and
 * the master key that encrypts the keys of the account's nodes.
 *
 * @author Neembuu Uploader contributors
 */
public final class MegaSession {

    private final String sessionId;
    private final byte[] masterKey;
    private volatile String rootHandle;

    public MegaSession(String sessionId, byte[] masterKey) {
        this.sessionId = sessionId;
        this.masterKey = masterKey.clone();
    }

    public String getSessionId() {
        return sessionId;
    }

    public byte[] getMasterKey() {
        return masterKey.clone();
    }

    /**
     * @return the handle of the Cloud Drive root folder, once fetched
     */
    public String getRootHandle() {
        return rootHandle;
    }

    public void setRootHandle(String rootHandle) {
        this.rootHandle = rootHandle;
    }

    @Override
    public String toString() {
        // Never expose the session id or the key in logs.
        return "MegaSession";
    }
}
