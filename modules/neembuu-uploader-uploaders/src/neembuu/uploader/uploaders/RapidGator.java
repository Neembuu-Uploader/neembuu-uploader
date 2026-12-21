/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.uploaders;

import shashaank.smallmodule.SmallModule;
import neembuu.uploader.interfaces.Uploader;
import neembuu.uploader.interfaces.Account;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import neembuu.uploader.accounts.RapidGatorAccount;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.uploaders.NUMaxFileSizeException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpPost;
import neembuu.uploader.interfaces.UploadStatus;
import neembuu.uploader.interfaces.UploaderAccountNecessary;
import neembuu.uploader.interfaces.abstractimpl.AbstractUploader;
import neembuu.uploader.utils.NULogger;
import org.apache.http.HttpResponse;
import org.apache.http.NameValuePair;
import org.apache.http.client.HttpClient;
import org.apache.http.client.entity.UrlEncodedFormEntity;
import org.apache.http.entity.mime.HttpMultipartMode;
import org.apache.http.entity.mime.MultipartEntity;
import org.apache.http.message.BasicNameValuePair;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.protocol.HttpContext;
import org.apache.http.util.EntityUtils;
import org.json.JSONObject;

/**
 * Uploads to RapidGator.net through the official API v2
 * (https://rapidgator.net/article/api/file#upload):
 * <ol>
 * <li>{@code file/upload} with the token, file name, MD5 and size opens an
 * upload session. If the file is already on RapidGator (same hash) the
 * session is immediately {@code Done} and nothing is sent.</li>
 * <li>Otherwise the file is posted as multipart field {@code file} to the
 * session's {@code url}.</li>
 * <li>{@code file/upload_info} is polled until the session is {@code Done}
 * (or {@code Fail}); the download link is {@code upload.file.url}.</li>
 * </ol>
 * An account is required: the API has no anonymous upload.
 *
 * @author vigneshwaran
 * @author davidepastore
 */
@SmallModule(
    exports={RapidGator.class,RapidGatorAccount.class},
    interfaces={Uploader.class,Account.class},
    name="RapidGator.net"
)
public class RapidGator extends AbstractUploader implements UploaderAccountNecessary {

    RapidGatorAccount rapidGatorAccount = (RapidGatorAccount) getAccountsProvider().getAccount("RapidGator.net");

    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private final HttpContext httpContext = new BasicHttpContext();

    /** Base URL of the RapidGator API v2. */
    static final String API_URL = "https://rapidgator.net/api/v2/";

    /** Upload session states (property {@code state} of {@code upload}). */
    static final int STATE_UPLOADING = 0;
    static final int STATE_PROCESSING = 1;
    static final int STATE_DONE = 2;
    static final int STATE_FAIL = 3;

    /** Used when the API does not report the account's limit. */
    static final long DEFAULT_MAX_FILE_SIZE = 5368709120L; // 5 GB

    private static final int MAX_POLLS = 40;
    private static final long POLL_INTERVAL_MS = 3000;

    public RapidGator() {
        downURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        delURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        host = "RapidGator.net";
        maxFileSizeLimit = DEFAULT_MAX_FILE_SIZE;

        if (rapidGatorAccount.loginsuccessful) {
            host = rapidGatorAccount.username + " | RapidGator.net";
            maxFileSizeLimit = maxFileSize(rapidGatorAccount.getMaxFileSize());
        }
    }

    @Override
    public void run() {
        try {
            if (rapidGatorAccount.loginsuccessful) {
                host = rapidGatorAccount.username + " | RapidGator.net";
                maxFileSizeLimit = maxFileSize(rapidGatorAccount.getMaxFileSize());
            } else {
                host = "RapidGator.net";
                uploadInvalid();
                return;
            }

            if (file.length() > maxFileSizeLimit) {
                throw new NUMaxFileSizeException(maxFileSizeLimit, file.getName(), host);
            }
            uploadInitialising();

            NULogger.getLogger().info("** RapidGator.net ** => Computing the MD5 of the file ...");
            String hash = md5Hex(file);

            String responseString = initUpload(hash);
            if (isTokenRejected(responseString)) {
                NULogger.getLogger().info("** RapidGator.net ** => Token rejected, logging in again ...");
                if (!rapidGatorAccount.requestToken()) {
                    throw new Exception("RapidGator login failed: " + RapidGatorAccount.parseErrorDetails(responseString));
                }
                responseString = initUpload(hash);
            }

            JSONObject upload = parseUpload(responseString);
            if (upload == null) {
                throw new Exception("file/upload failed: " + RapidGatorAccount.parseErrorDetails(responseString));
            }
            String uploadId = uploadId(upload);
            int state = uploadState(upload);

            if (state == STATE_UPLOADING) {
                String uploadURL = uploadUrl(upload);
                if (uploadURL == null || uploadId == null) {
                    throw new Exception("file/upload returned no upload URL: " + responseString);
                }
                NUHttpPost httpPost = new NUHttpPost(uploadURL);
                MultipartEntity mpEntity = new MultipartEntity(HttpMultipartMode.BROWSER_COMPATIBLE);
                mpEntity.addPart("file", createMonitoredFileBody());
                httpPost.setEntity(mpEntity);

                NULogger.getLogger().log(Level.INFO, "executing request {0}", httpPost.getRequestLine());
                NULogger.getLogger().info("** RapidGator.net ** => Uploading your file now ...");
                uploading();
                HttpResponse httpResponse = httpclient.execute(httpPost, httpContext);
                responseString = EntityUtils.toString(httpResponse.getEntity());
                NULogger.getLogger().log(Level.INFO, "** RapidGator.net ** => Upload server answered: {0}", responseString);

                gettingLink();
                // The upload server may already answer with the finished session.
                JSONObject posted = parseUpload(responseString);
                if (posted != null && uploadState(posted) == STATE_DONE && downloadLink(posted) != null) {
                    upload = posted;
                } else {
                    upload = pollUploadInfo(uploadId);
                }
                state = upload == null ? -1 : uploadState(upload);
            } else if (state == STATE_DONE) {
                NULogger.getLogger().info("** RapidGator.net ** => Instant upload: the file is already on RapidGator.");
                gettingLink();
            } else if (state == STATE_PROCESSING && uploadId != null) {
                gettingLink();
                upload = pollUploadInfo(uploadId);
                state = upload == null ? -1 : uploadState(upload);
            }

            String downloadlink = upload == null ? null : downloadLink(upload);
            if (state != STATE_DONE || downloadlink == null) {
                NULogger.getLogger().log(Level.INFO, "** RapidGator.net ** => Upload not completed (state {0})", state);
                uploadFailed();
                return;
            }

            NULogger.getLogger().log(Level.INFO, "Download link : {0}", downloadlink);
            downURL = downloadlink;
            delURL = UploadStatus.NA.getLocaleSpecificString();
            uploadFinished();
        } catch (NUException ex) {
            ex.printError();
            uploadInvalid();
        } catch (Exception e) {
            NULogger.getLogger().log(Level.SEVERE, "** RapidGator.net ** => {0}", e.toString());
            uploadFailed();
        }
    }

    /** Calls {@code file/upload} for the current file. */
    private String initUpload(String hash) throws Exception {
        NUHttpPost httpPost = new NUHttpPost(API_URL + "file/upload");
        httpPost.setEntity(new UrlEncodedFormEntity(
                uploadParams(rapidGatorAccount.getToken(), file.getName(), hash, file.length()), "UTF-8"));
        HttpResponse httpResponse = httpclient.execute(httpPost, httpContext);
        return EntityUtils.toString(httpResponse.getEntity());
    }

    /**
     * Polls {@code file/upload_info} until the session is no longer uploading
     * or processing.
     * @return the last {@code upload} object, or {@code null} if the API
     * answered with an error.
     */
    private JSONObject pollUploadInfo(String uploadId) throws Exception {
        JSONObject upload = null;
        for (int i = 0; i < MAX_POLLS; i++) {
            NUHttpPost httpPost = new NUHttpPost(API_URL + "file/upload_info");
            httpPost.setEntity(new UrlEncodedFormEntity(
                    uploadInfoParams(rapidGatorAccount.getToken(), uploadId), "UTF-8"));
            HttpResponse httpResponse = httpclient.execute(httpPost, httpContext);
            String responseString = EntityUtils.toString(httpResponse.getEntity());
            upload = parseUpload(responseString);
            if (upload == null) {
                NULogger.getLogger().log(Level.INFO, "** RapidGator.net ** => file/upload_info failed: {0}",
                        RapidGatorAccount.parseErrorDetails(responseString));
                return null;
            }
            int state = uploadState(upload);
            if (state != STATE_UPLOADING && state != STATE_PROCESSING) {
                return upload;
            }
            NULogger.getLogger().log(Level.INFO, "** RapidGator.net ** => Attempt {0}: file still {1}",
                    new Object[]{i + 1, upload.optString("state_label", String.valueOf(state))});
            Thread.sleep(POLL_INTERVAL_MS);
        }
        return upload;
    }

    /**
     * @param accountLimit the account's limit reported by the API, or -1.
     * @return the limit to enforce.
     */
    static long maxFileSize(long accountLimit) {
        return accountLimit > 0 ? accountLimit : DEFAULT_MAX_FILE_SIZE;
    }

    /** Form parameters of {@code file/upload}. */
    static List<NameValuePair> uploadParams(String token, String name, String hash, long size) {
        List<NameValuePair> params = new ArrayList<NameValuePair>();
        params.add(new BasicNameValuePair("token", token));
        params.add(new BasicNameValuePair("name", name));
        params.add(new BasicNameValuePair("hash", hash));
        params.add(new BasicNameValuePair("size", String.valueOf(size)));
        return params;
    }

    /** Form parameters of {@code file/upload_info}. */
    static List<NameValuePair> uploadInfoParams(String token, String uploadId) {
        List<NameValuePair> params = new ArrayList<NameValuePair>();
        params.add(new BasicNameValuePair("token", token));
        params.add(new BasicNameValuePair("upload_id", uploadId));
        return params;
    }

    /**
     * Reads the {@code upload} object of a {@code file/upload} or
     * {@code file/upload_info} response.
     * @param response the response body.
     * @return the object, or {@code null} if the status is not 200, the body
     * is not JSON or the object is missing.
     */
    static JSONObject parseUpload(String response) {
        JSONObject json = parse(response);
        if (json == null || json.optInt("status", -1) != 200) {
            return null;
        }
        JSONObject data = json.optJSONObject("response");
        return data == null ? null : data.optJSONObject("upload");
    }

    /**
     * Whether a response is an authentication error, i.e. the token has
     * expired or is invalid and a new login may help.
     */
    static boolean isTokenRejected(String response) {
        JSONObject json = parse(response);
        if (json == null) {
            return false;
        }
        int status = json.optInt("status", -1);
        return status == 401 || status == 403 || status == 404;
    }

    /** @return {@code upload.state}, or -1 if missing. */
    static int uploadState(JSONObject upload) {
        return upload.optInt("state", -1);
    }

    /** @return {@code upload.upload_id}, or {@code null} if missing/empty. */
    static String uploadId(JSONObject upload) {
        return nonEmpty(upload.optString("upload_id", null));
    }

    /** @return {@code upload.url} (where to post the file), or {@code null}. */
    static String uploadUrl(JSONObject upload) {
        return nonEmpty(upload.optString("url", null));
    }

    /**
     * @return {@code upload.file.url} (the download link), or {@code null}
     * while the file is not ready ({@code "file":[]}).
     */
    static String downloadLink(JSONObject upload) {
        JSONObject fileObject = upload.optJSONObject("file");
        return fileObject == null ? null : nonEmpty(fileObject.optString("url", null));
    }

    /** Hex MD5 of a file, as {@code file/upload} expects in {@code hash}. */
    static String md5Hex(File file) throws IOException {
        InputStream in = new FileInputStream(file);
        try {
            return md5Hex(in);
        } finally {
            in.close();
        }
    }

    /** Hex MD5 of a stream (read to the end, not closed). */
    static String md5Hex(InputStream in) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("MD5");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        byte[] buffer = new byte[65536];
        int read;
        while ((read = in.read(buffer)) != -1) {
            digest.update(buffer, 0, read);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : digest.digest()) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }

    private static String nonEmpty(String value) {
        return (value == null || value.isEmpty()) ? null : value;
    }

    private static JSONObject parse(String response) {
        if (response == null) {
            return null;
        }
        try {
            return new JSONObject(response);
        } catch (Exception e) {
            return null;
        }
    }
}
