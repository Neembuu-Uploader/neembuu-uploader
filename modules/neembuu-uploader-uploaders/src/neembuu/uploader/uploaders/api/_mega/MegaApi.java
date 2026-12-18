/*
 * Copyright (C) 2026 Neembuu Uploader contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package neembuu.uploader.uploaders.api._mega;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.logging.Level;
import neembuu.uploader.httpclient.httprequest.NUHttpPost;
import neembuu.uploader.utils.NULogger;
import org.apache.http.Header;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.util.EntityUtils;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * A minimal client of the MEGA API (https://g.api.mega.co.nz/cs): login,
 * upload and public links.
 * <p>
 * Every command is a JSON object POSTed inside a JSON array to
 * {@code /cs?id=<sequence>&sid=<session id>}; the answer is an array with one
 * result per command, or a bare negative error number. EAGAIN (-3) and
 * HTTP 5xx are retried with the same sequence number, and an HTTP 402 with
 * an X-Hashcash challenge is answered with the proof of work.
 * Request formats follow the MEGA SDK (src/commands.cpp) and go-mega.
 *
 * @author Neembuu Uploader contributors
 */
public class MegaApi {

    public static final String API_URL = "https://g.api.mega.co.nz/cs";

    private static final int MAX_RETRIES = 8;
    private static final long HASHCASH_TIME_LIMIT = 5 * 60 * 1000L;

    private final HttpClient httpClient;
    private final SecureRandom random = new SecureRandom();
    private long sequence;
    private String sessionId;

    /**
     * @param httpClient the client used for all requests
     * @param sessionId the session id, or null before login
     */
    public MegaApi(HttpClient httpClient, String sessionId) {
        this.httpClient = httpClient;
        this.sessionId = sessionId;
        this.sequence = random.nextInt(Integer.MAX_VALUE);
    }

    /**
     * Send one command.
     * @param command the command object
     * @return the result of the command: a JSONObject, JSONArray, String or Number
     * @throws IOException on network errors
     * @throws MegaApiException if the API returns an error code
     */
    public Object request(JSONObject command) throws IOException, MegaApiException {
        String body = "[" + command.toString() + "]";
        String url = API_URL + "?id=" + (sequence++) + (sessionId != null ? "&sid=" + sessionId : "");
        String hashcash = null;
        long backoff = 250;
        boolean wait = false;
        IOException lastIo = null;
        for (int attempt = 0; attempt <= MAX_RETRIES; attempt++) {
            if (wait) {
                sleep(backoff);
                backoff = Math.min(backoff * 2, 8000);
            }
            wait = true;
            NUHttpPost post = new NUHttpPost(url);
            post.setEntity(new StringEntity(body, ContentType.APPLICATION_JSON));
            if (hashcash != null) {
                post.setHeader("X-Hashcash", hashcash);
            }
            HttpResponse response;
            String text;
            try {
                response = httpClient.execute(post);
                text = response.getEntity() == null ? "" : EntityUtils.toString(response.getEntity(), "UTF-8");
            } catch (IOException ex) {
                lastIo = ex;
                continue;
            }
            int status = response.getStatusLine().getStatusCode();
            if (status == 402) {
                Header header = response.getFirstHeader("X-Hashcash");
                MegaHashcash challenge = MegaHashcash.parse(header == null ? null : header.getValue());
                if (challenge == null) {
                    throw new IOException("MEGA API answered 402 without a valid X-Hashcash challenge");
                }
                NULogger.getLogger().log(Level.INFO, "MEGA asks for a proof of work (easiness {0})",
                        challenge.getEasiness());
                hashcash = challenge.solve(System.currentTimeMillis() + HASHCASH_TIME_LIMIT);
                if (hashcash == null) {
                    throw new IOException("Could not solve the MEGA proof of work in time");
                }
                // Repeat the request with the answer at once.
                wait = false;
                continue;
            }
            if (status >= 500) {
                lastIo = new IOException("MEGA API HTTP status " + status);
                continue;
            }
            if (status != 200) {
                throw new IOException("MEGA API HTTP status " + status);
            }
            try {
                return parseResponse(text);
            } catch (MegaApiException ex) {
                if (ex.getCode() != MegaApiException.EAGAIN) {
                    throw ex;
                }
                lastIo = new IOException("MEGA API is busy (EAGAIN)");
            }
        }
        throw lastIo != null ? lastIo : new IOException("MEGA API request failed");
    }

    private static void sleep(long millis) throws IOException {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted");
        }
    }

    /**
     * Read the answer to a single command.
     * @param body the response body
     * @return the command result
     * @throws MegaApiException if the answer is an error code
     */
    public static Object parseResponse(String body) throws MegaApiException {
        String s = body == null ? "" : body.trim();
        if (s.startsWith("[")) {
            JSONArray array;
            try {
                array = new JSONArray(s);
            } catch (JSONException ex) {
                throw new MegaApiException(MegaApiException.EINTERNAL, "Malformed MEGA API response");
            }
            if (array.length() == 0) {
                throw new MegaApiException(MegaApiException.EINTERNAL, "Empty MEGA API response");
            }
            Object result = array.opt(0);
            if (result instanceof Number && ((Number) result).intValue() < 0) {
                throw new MegaApiException(((Number) result).intValue());
            }
            if (result instanceof JSONObject && ((JSONObject) result).has("err")) {
                throw new MegaApiException(((JSONObject) result).optInt("err", MegaApiException.EINTERNAL));
            }
            return result;
        }
        if (s.matches("-?\\d+")) {
            int code = Integer.parseInt(s);
            if (code < 0) {
                throw new MegaApiException(code);
            }
            return Integer.valueOf(code);
        }
        throw new MegaApiException(MegaApiException.EINTERNAL, "Unexpected MEGA API response");
    }

    /**
     * Build a JSON object from key, value pairs.
     * @param keyValues alternating keys and values
     * @return the object
     */
    static JSONObject json(Object... keyValues) {
        JSONObject o = new JSONObject();
        try {
            for (int i = 0; i < keyValues.length; i += 2) {
                o.put((String) keyValues[i], keyValues[i + 1]);
            }
        } catch (JSONException ex) {
            throw new IllegalArgumentException(ex);
        }
        return o;
    }

    private JSONObject requestObject(JSONObject command) throws IOException, MegaApiException {
        Object result = request(command);
        if (!(result instanceof JSONObject)) {
            throw new MegaApiException(MegaApiException.EINTERNAL,
                    "Unexpected answer to \"" + command.optString("a") + "\"");
        }
        return (JSONObject) result;
    }

    // ------------------------------------------------------------------
    // Login
    // ------------------------------------------------------------------

    /**
     * Log in: "us0" prelogin to learn the account version (and salt), then
     * "us" with the user hash; decrypts the master key and the session id.
     * The returned session is also used by this client from now on.
     * @param email the account e-mail
     * @param password the account password
     * @return the session
     * @throws IOException on network errors
     * @throws MegaApiException e.g. ENOENT for wrong credentials, EMFAREQUIRED
     * for accounts with two-factor authentication
     */
    public MegaSession login(String email, String password) throws IOException, MegaApiException {
        String user = email.trim().toLowerCase(Locale.ROOT);
        JSONObject prelogin = requestObject(json("a", "us0", "user", user));
        int version = prelogin.optInt("v", 0);
        byte[] passwordKey;
        String userHash;
        if (version == 1) {
            passwordKey = MegaCrypto.prepareKeyV1(password);
            userHash = MegaCrypto.userHashV1(user, passwordKey);
        } else if (version == 2) {
            String salt = prelogin.optString("s", "");
            if (salt.isEmpty()) {
                throw new MegaApiException(MegaApiException.EINTERNAL, "Prelogin returned no salt");
            }
            byte[] derived = MegaCrypto.deriveKeyV2(password, MegaCrypto.base64UrlDecode(salt));
            passwordKey = java.util.Arrays.copyOf(derived, 16);
            userHash = MegaCrypto.base64UrlEncode(java.util.Arrays.copyOfRange(derived, 16, 32));
        } else {
            throw new MegaApiException(MegaApiException.EINTERNAL, "Unsupported account version " + version);
        }
        byte[] sek = new byte[16];
        random.nextBytes(sek);
        JSONObject login = requestObject(json("a", "us", "user", user, "uh", userHash,
                "sek", MegaCrypto.base64UrlEncode(sek)));
        MegaSession session = sessionFromLogin(login, passwordKey);
        sessionId = session.getSessionId();
        return session;
    }

    /**
     * Read the answer to the "us" command.
     * @param login the answer
     * @param passwordKey the password key
     * @return the session
     * @throws MegaApiException if the answer has no usable session (ENOENT
     * when the password does not match)
     */
    public static MegaSession sessionFromLogin(JSONObject login, byte[] passwordKey) throws MegaApiException {
        String k = login.optString("k", "");
        if (k.isEmpty()) {
            throw new MegaApiException(MegaApiException.EINTERNAL, "Login answer has no master key");
        }
        byte[] masterKey;
        String sid;
        try {
            masterKey = MegaCrypto.decryptMasterKey(k, passwordKey);
            if (login.has("tsid")) {
                sid = MegaCrypto.sessionIdFromTsid(login.optString("tsid"), masterKey);
                if (sid == null) {
                    throw new MegaApiException(MegaApiException.ENOENT, "Wrong password");
                }
            } else if (login.has("csid") && login.has("privk")) {
                sid = MegaCrypto.sessionIdFromCsid(login.optString("csid"), login.optString("privk"), masterKey);
            } else {
                throw new MegaApiException(MegaApiException.EINTERNAL, "Login answer has no session id");
            }
        } catch (IllegalArgumentException ex) {
            // A wrong password key decrypts the private key to garbage.
            throw new MegaApiException(MegaApiException.ENOENT, "Cannot decrypt the session");
        }
        return new MegaSession(sid, masterKey);
    }

    // ------------------------------------------------------------------
    // Upload
    // ------------------------------------------------------------------

    /**
     * Fetch the file system ("f") and return the Cloud Drive root handle.
     * @return the root handle
     * @throws IOException on network errors
     * @throws MegaApiException on API errors
     */
    public String fetchRootHandle() throws IOException, MegaApiException {
        String root = findRootHandle(requestObject(json("a", "f", "c", 1)));
        if (root == null) {
            throw new MegaApiException(MegaApiException.EINTERNAL, "No Cloud Drive root node");
        }
        return root;
    }

    /**
     * @param fileSystem the answer to the "f" command
     * @return the handle of the node of type 2 (Cloud Drive root), or null
     */
    public static String findRootHandle(JSONObject fileSystem) {
        JSONArray nodes = fileSystem.optJSONArray("f");
        if (nodes == null) {
            return null;
        }
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject node = nodes.optJSONObject(i);
            if (node != null && node.optInt("t", -1) == 2) {
                return node.optString("h", null);
            }
        }
        return null;
    }

    /**
     * Ask for an upload URL ("u") for a file of the given size.
     * @param size the file size
     * @return the HTTPS upload URL
     * @throws IOException on network errors
     * @throws MegaApiException on API errors (e.g. EOVERQUOTA)
     */
    public String requestUploadUrl(long size) throws IOException, MegaApiException {
        JSONObject res = requestObject(json("a", "u", "ssl", 2, "s", size));
        String url = res.optString("p", "");
        if (url.isEmpty()) {
            throw new MegaApiException(MegaApiException.EINTERNAL, "No upload URL");
        }
        if (url.startsWith("http://")) {
            // As go-mega does when it asked for HTTPS ("ssl":2).
            url = "https://" + url.substring("http://".length());
        }
        return url;
    }

    /**
     * POST one encrypted chunk to the upload URL.
     * @param uploadUrl the URL returned by {@link #requestUploadUrl(long)}
     * @param position the position of the chunk in the file
     * @param cipherText the encrypted chunk
     * @param progress receives the bytes sent
     * @return the completion token after the last chunk, null before
     * @throws IOException on network or HTTP errors
     * @throws MegaApiException if the storage server returns an error code
     */
    public String uploadChunk(String uploadUrl, long position, byte[] cipherText, MegaChunkEntity.Progress progress)
            throws IOException, MegaApiException {
        NUHttpPost post = new NUHttpPost(uploadUrl + "/" + position);
        post.setEntity(new MegaChunkEntity(cipherText, progress));
        HttpResponse response = httpClient.execute(post);
        byte[] body = response.getEntity() == null ? new byte[0] : EntityUtils.toByteArray(response.getEntity());
        int status = response.getStatusLine().getStatusCode();
        if (status != 200) {
            throw new IOException("MEGA upload server HTTP status " + status);
        }
        return parseChunkResponse(body);
    }

    /**
     * Read the answer of the upload server to a chunk: nothing (or "0") while
     * more chunks are expected, a negative error number, or the completion
     * token - base64url text, or 36 raw bytes as newer servers send it to
     * the SDK (TransferSlot::doio, UPLOADTOKENLEN).
     * @param body the response body
     * @return the completion token, base64url, or null if there is none yet
     * @throws MegaApiException if the body is an error code
     * @throws IOException if the body is not understood
     */
    public static String parseChunkResponse(byte[] body) throws MegaApiException, IOException {
        if (body.length == 36 && !isBase64Url(body)) {
            return MegaCrypto.base64UrlEncode(body);
        }
        String s = new String(body, "ISO-8859-1").trim();
        if (s.isEmpty() || "0".equals(s)) {
            return null;
        }
        if (s.matches("-\\d+")) {
            throw new MegaApiException(Integer.parseInt(s), "Upload chunk rejected");
        }
        if (isBase64Url(s.getBytes("ISO-8859-1"))) {
            return s;
        }
        throw new IOException("Unexpected answer of the MEGA upload server");
    }

    private static boolean isBase64Url(byte[] b) {
        for (byte c : b) {
            boolean ok = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '_';
            if (!ok) {
                return false;
            }
        }
        return b.length > 0;
    }

    /**
     * Create the file node ("p") from the completion token.
     * @param target the parent folder handle
     * @param completionToken the token returned by the last chunk
     * @param attributes the encrypted attributes
     * @param encryptedKey the node key encrypted with the master key
     * @return the handle of the new node
     * @throws IOException on network errors
     * @throws MegaApiException on API errors
     */
    public String putFile(String target, String completionToken, String attributes, String encryptedKey)
            throws IOException, MegaApiException {
        JSONObject node = json("h", completionToken, "t", 0, "a", attributes, "k", encryptedKey);
        JSONObject res = requestObject(json("a", "p", "t", target,
                "n", new JSONArray().put(node), "i", requestId()));
        String handle = findNewNodeHandle(res);
        if (handle == null) {
            throw new MegaApiException(MegaApiException.EINTERNAL, "No node in the answer to \"p\"");
        }
        return handle;
    }

    /**
     * @param res the answer to the "p" command
     * @return the handle of the first new node, or null
     */
    public static String findNewNodeHandle(JSONObject res) {
        JSONArray f = res.optJSONArray("f");
        if (f == null || f.length() == 0 || f.optJSONObject(0) == null) {
            return null;
        }
        String h = f.optJSONObject(0).optString("h", "");
        return h.isEmpty() ? null : h;
    }

    /**
     * Export a node ("l").
     * @param nodeHandle the node handle
     * @return the public handle
     * @throws IOException on network errors
     * @throws MegaApiException on API errors
     */
    public String exportNode(String nodeHandle) throws IOException, MegaApiException {
        Object res = request(json("a", "l", "n", nodeHandle));
        if (!(res instanceof String) || ((String) res).isEmpty()) {
            throw new MegaApiException(MegaApiException.EINTERNAL, "No public handle");
        }
        return (String) res;
    }

    private String requestId() {
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        StringBuilder sb = new StringBuilder(10);
        for (int i = 0; i < 10; i++) {
            sb.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        return sb.toString();
    }
}
