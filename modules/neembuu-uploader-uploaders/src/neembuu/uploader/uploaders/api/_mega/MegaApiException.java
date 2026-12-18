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
 * An error code returned by the MEGA API (negative numbers, see the SDK's
 * include/mega/types.h and go-mega errors.go).
 *
 * @author Neembuu Uploader contributors
 */
public class MegaApiException extends Exception {

    public static final int EINTERNAL = -1;
    public static final int EARGS = -2;
    public static final int EAGAIN = -3;
    public static final int ERATELIMIT = -4;
    public static final int ENOENT = -9;
    public static final int EACCESS = -11;
    public static final int EKEY = -14;
    public static final int ESID = -15;
    public static final int EBLOCKED = -16;
    public static final int EOVERQUOTA = -17;
    public static final int EMFAREQUIRED = -26;

    private static final String[] NAMES = {
        "OK", "EINTERNAL", "EARGS", "EAGAIN", "ERATELIMIT", "EFAILED", "ETOOMANY", "ERANGE",
        "EEXPIRED", "ENOENT", "ECIRCULAR", "EACCESS", "EEXIST", "EINCOMPLETE", "EKEY", "ESID",
        "EBLOCKED", "EOVERQUOTA", "ETEMPUNAVAIL", "ETOOMANYCONNECTIONS", "EWRITE", "EREAD",
        "EAPPKEY", "ESSL", "EGOINGOVERQUOTA", "E25", "EMFAREQUIRED"
    };

    private final int code;

    public MegaApiException(int code) {
        super("MEGA API error " + code + " (" + name(code) + ")");
        this.code = code;
    }

    public MegaApiException(int code, String message) {
        super(message + ": MEGA API error " + code + " (" + name(code) + ")");
        this.code = code;
    }

    /**
     * @return the (negative) error code
     */
    public int getCode() {
        return code;
    }

    /**
     * @param code an error code
     * @return its symbolic name
     */
    public static String name(int code) {
        if (code <= 0 && -code < NAMES.length) {
            return NAMES[-code];
        }
        return "UNKNOWN";
    }
}
