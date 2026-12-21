/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.uploaders;

import shashaank.smallmodule.SmallModule;
import neembuu.uploader.interfaces.Uploader;
import java.io.UnsupportedEncodingException;
import java.security.SecureRandom;
import java.util.Random;
import java.util.logging.Level;
import java.util.logging.Logger;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.uploaders.NUMaxFileSizeException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpPost;
import neembuu.uploader.interfaces.UploadStatus;
import neembuu.uploader.interfaces.abstractimpl.AbstractUploader;
import neembuu.uploader.uploaders.common.MonitoredFileEntity;
import neembuu.uploader.utils.NULogger;
import org.apache.http.HttpResponse;
import org.apache.http.HttpStatus;
import org.apache.http.client.HttpClient;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.protocol.HttpContext;
import org.apache.http.util.EntityUtils;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Filebin.net, through its public API (https://filebin.net/api).
 * <p>
 * Uploads are anonymous: the file is sent as the raw request body with a
 * POST to https://filebin.net/{bin}/{filename}, and the bin is created on
 * the fly. Each upload goes to a new bin with a random id, like the one the
 * website picks. The API answers with JSON describing the bin and the file.
 * <p>
 * The download link is the bin page, which lists the file with its size
 * and the bin's expiry. Bins expire: filebin.net deletes them automatically
 * after a few days (6 days after the upload at the time of writing; the home
 * page says "5 days from now"), and the reply says when in bin.expired_at.
 * Anyone with the bin URL can delete it, but only with an HTTP DELETE, so
 * there is no delete link. Filebin documents no per-file size limit and no
 * list of refused file types: it may refuse a file (HTTP 403), or all uploads
 * while the service's storage is full (HTTP 507).
 */
@SmallModule(
    exports={Filebin.class},
    interfaces={Uploader.class},
    name="Filebin.net"
)
public class Filebin extends AbstractUploader{

    static final String BASE_URL = "https://filebin.net/";

    /**
     * Bin ids made of 16 lowercase letters and digits, like the ones the
     * website generates (e.g. 7ka37szrd3mazgot).
     */
    static final int BIN_ID_LENGTH = 16;
    private static final String BIN_ID_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789";
    private static final Random RANDOM = new SecureRandom();

    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private final HttpContext httpContext = new BasicHttpContext();
    private HttpResponse httpResponse;
    private NUHttpPost httpPost;
    private String responseString;

    private String downloadlink = "";
    private String deletelink = "";

    public Filebin() {
        downURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        delURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        host = "Filebin.net";
        maxFileSizeLimit = Long.MAX_VALUE; // No documented per-file limit
    }

    /**
     * @param random the source of randomness
     * @return a new bin id of {@link #BIN_ID_LENGTH} lowercase letters and digits
     */
    static String newBinId(Random random) {
        StringBuilder bin = new StringBuilder(BIN_ID_LENGTH);
        for (int i = 0; i < BIN_ID_LENGTH; i++) {
            bin.append(BIN_ID_CHARS.charAt(random.nextInt(BIN_ID_CHARS.length())));
        }
        return bin.toString();
    }

    /**
     * Percent-encode a path segment as UTF-8: everything but letters, digits
     * and "-._~" is encoded, so spaces become %20 (not +).
     * @param segment the bin id or file name
     * @return the encoded segment
     */
    static String encodePathSegment(String segment) {
        byte[] bytes;
        try {
            bytes = segment.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
        StringBuilder encoded = new StringBuilder(bytes.length);
        for (byte b : bytes) {
            int c = b & 0xff;
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '.' || c == '_' || c == '~') {
                encoded.append((char) c);
            } else {
                encoded.append('%').append(Character.toUpperCase(Character.forDigit(c >> 4, 16)))
                        .append(Character.toUpperCase(Character.forDigit(c & 0xf, 16)));
            }
        }
        return encoded.toString();
    }

    /**
     * @param bin the bin id
     * @return the bin page, e.g. https://filebin.net/7ka37szrd3mazgot
     */
    static String binUrl(String bin) {
        return BASE_URL + encodePathSegment(bin);
    }

    /**
     * The URL a file is uploaded to, and downloaded from.
     * @param bin the bin id
     * @param fileName the file name
     * @return e.g. https://filebin.net/7ka37szrd3mazgot/photo.jpg
     */
    static String fileUrl(String bin, String fileName) {
        return binUrl(bin) + "/" + encodePathSegment(fileName);
    }

    /**
     * The links of a successful upload.
     */
    static final class UploadResult {
        /** The bin page. */
        final String binUrl;
        /** The file URL, under the name filebin stored the file as. */
        final String fileUrl;
        /** When the bin expires (RFC 3339), or an empty string. */
        final String expiresAt;

        UploadResult(String binUrl, String fileUrl, String expiresAt) {
            this.binUrl = binUrl;
            this.fileUrl = fileUrl;
            this.expiresAt = expiresAt;
        }
    }

    /**
     * Read the bin and the file from the JSON the API answers with (HTTP
     * 201), e.g. {"bin":{"id":"mybin",...,"expired_at":"..."},
     * "file":{"filename":"photo.jpg",...}}.
     * @param statusCode the HTTP status code of the upload response
     * @param response the upload response
     * @return the links of the upload
     * @throws Exception if the upload failed: errors are plain text messages
     * with a 4xx or 5xx status
     */
    static UploadResult parseUploadResponse(int statusCode, String response) throws Exception {
        if (statusCode != HttpStatus.SC_CREATED) {
            String message = response == null ? "" : response.trim();
            throw new Exception("Filebin.net upload failed (HTTP " + statusCode + ")"
                    + (message.isEmpty() ? "" : ": " + message));
        }

        JSONObject json;
        try {
            json = new JSONObject(response);
        } catch (JSONException e) {
            throw new Exception("Unexpected Filebin.net upload response: " + response);
        }

        JSONObject bin = json.optJSONObject("bin");
        JSONObject file = json.optJSONObject("file");
        String binId = bin == null ? "" : bin.optString("id");
        String fileName = file == null ? "" : file.optString("filename");
        if (binId.isEmpty() || fileName.isEmpty()) {
            throw new Exception("No bin or file name in the Filebin.net upload response: " + response);
        }
        return new UploadResult(binUrl(binId), fileUrl(binId, fileName), bin.optString("expired_at"));
    }

    @Override
    public void run() {
        try {
            if (file.length() > maxFileSizeLimit) {
                throw new NUMaxFileSizeException(maxFileSizeLimit, file.getName(), host);
            }
            uploadInitialising();

            String bin = newBinId(RANDOM);
            httpPost = new NUHttpPost(fileUrl(bin, file.getName()));
            MonitoredFileEntity entity = createMonitoredFileEntity();
            entity.setContentType("application/octet-stream");
            httpPost.setEntity(entity);

            NULogger.getLogger().log(Level.INFO, "executing request {0}", httpPost.getRequestLine());
            NULogger.getLogger().info("Now uploading your file into Filebin.net");
            uploading();
            httpResponse = httpclient.execute(httpPost, httpContext);
            responseString = EntityUtils.toString(httpResponse.getEntity());

            gettingLink();
            UploadResult result = parseUploadResponse(httpResponse.getStatusLine().getStatusCode(), responseString);
            downloadlink = result.binUrl;
            deletelink = UploadStatus.NA.getLocaleSpecificString();

            NULogger.getLogger().log(Level.INFO, "File URL : {0}", result.fileUrl);
            NULogger.getLogger().log(Level.INFO, "Bin expires at : {0}", result.expiresAt);
            NULogger.getLogger().log(Level.INFO, "Delete link : {0}", deletelink);
            NULogger.getLogger().log(Level.INFO, "Download link : {0}", downloadlink);
            downURL = downloadlink;
            delURL = deletelink;

            uploadFinished();
        } catch(NUException ex){
            ex.printError();
            uploadInvalid();
        } catch (Exception e) {
            Logger.getLogger(getClass().getName()).log(Level.SEVERE, null, e);
            uploadFailed();
        }
    }
}
