/*
 * Copyright (C) 2026 Neembuu Uploader contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package neembuu.uploader.uploaders.api._mega;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import org.apache.http.entity.AbstractHttpEntity;

/**
 * The body of one encrypted chunk POSTed to a MEGA upload URL. It writes the
 * bytes in small slices and reports each slice, so the uploader can show
 * progress and speed.
 *
 * @author Neembuu Uploader contributors
 */
public class MegaChunkEntity extends AbstractHttpEntity {

    /** Receives the number of bytes written to the connection. */
    public interface Progress {
        void sent(int bytes);
    }

    private static final int SLICE = 16 * 1024;

    private final byte[] data;
    private final Progress progress;

    public MegaChunkEntity(byte[] data, Progress progress) {
        this.data = data;
        this.progress = progress;
        setContentType("application/octet-stream");
    }

    @Override
    public boolean isRepeatable() {
        return true;
    }

    @Override
    public long getContentLength() {
        return data.length;
    }

    @Override
    public InputStream getContent() {
        return new ByteArrayInputStream(data);
    }

    @Override
    public void writeTo(OutputStream out) throws IOException {
        for (int off = 0; off < data.length; off += SLICE) {
            int len = Math.min(SLICE, data.length - off);
            out.write(data, off, len);
            if (progress != null) {
                progress.sent(len);
            }
        }
        out.flush();
    }

    @Override
    public boolean isStreaming() {
        return false;
    }
}
