/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.uploaders;

import shashaank.smallmodule.SmallModule;
import neembuu.uploader.interfaces.Uploader;
import neembuu.uploader.interfaces.Account;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.logging.Level;
import java.util.logging.Logger;
import neembuu.uploader.accounts.PixeldrainAccount;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.uploaders.NUMaxFileSizeException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.interfaces.UploadStatus;
import neembuu.uploader.interfaces.UploaderAccountNecessary;
import neembuu.uploader.interfaces.abstractimpl.AbstractUploader;
import neembuu.uploader.uploaders.common.MonitoredFileEntity;
import neembuu.uploader.utils.NULogger;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.client.methods.HttpPut;
import org.apache.http.util.EntityUtils;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Uploads to pixeldrain.com with the official API (https://pixeldrain.com/api):
 * the file is the raw body of {@code PUT /api/file/{name}}, authenticated with
 * the account's API key. Anonymous uploads are not supported by pixeldrain.
 *
 * @author Neembuu Uploader
 */
@SmallModule(
    exports={Pixeldrain.class,PixeldrainAccount.class},
    interfaces={Uploader.class,Account.class},
    name="Pixeldrain.com"
)
public class Pixeldrain extends AbstractUploader implements UploaderAccountNecessary {

    PixeldrainAccount pixeldrainAccount = (PixeldrainAccount) getAccountsProvider().getAccount("Pixeldrain.com");

    private final HttpClient httpclient = NUHttpClient.getHttpClient();

    /** Longest file name the API accepts. */
    static final int MAX_NAME_LENGTH = 255;

    public Pixeldrain() {
        host = "Pixeldrain.com";
        downURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        delURL = UploadStatus.NA.getLocaleSpecificString();
        if (pixeldrainAccount.loginsuccessful) {
            host = pixeldrainAccount.getDisplayName() + " | Pixeldrain.com";
            if (pixeldrainAccount.getFileSizeLimit() > 0) {
                maxFileSizeLimit = pixeldrainAccount.getFileSizeLimit();
            }
        }
    }

    /**
     * Build the URL of {@code PUT /file/{name}}.
     * @param fileName the name of the uploaded file
     * @return the upload URL, with the name encoded as a path segment
     */
    static String uploadUrl(String fileName) {
        return PixeldrainAccount.API_URL + "/file/" + encodePathSegment(fileName);
    }

    /**
     * Percent-encode a string for use as one URL path segment (spaces become
     * %20, not +).
     */
    static String encodePathSegment(String segment) {
        try {
            return URLEncoder.encode(segment, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /**
     * Read the ID of the uploaded file from a PUT /file/{name} response.
     * @param json the response body
     * @return the file ID, or null if the upload did not succeed
     */
    static String parseFileId(String json) {
        try {
            JSONObject object = new JSONObject(json);
            if (!object.optBoolean("success", false)) {
                return null;
            }
            String id = object.optString("id", "");
            return id.isEmpty() ? null : id;
        } catch (JSONException ex) {
            return null;
        }
    }

    /**
     * Describe an error response ("value: message") for the log.
     * @param json the response body
     * @return the description, or the raw body if it is not an error object
     */
    static String parseError(String json) {
        try {
            JSONObject object = new JSONObject(json);
            if (object.has("value")) {
                return object.optString("value") + ": " + object.optString("message", "");
            }
        } catch (JSONException ex) {
            //Not JSON: return the body as it is.
        }
        return json;
    }

    /**
     * @param fileId the ID of an uploaded file
     * @return the link of the file's download page
     */
    static String downloadLink(String fileId) {
        return "https://pixeldrain.com/u/" + fileId;
    }

    @Override
    public void run() {
        try {
            if (pixeldrainAccount.loginsuccessful) {
                host = pixeldrainAccount.getDisplayName() + " | Pixeldrain.com";
                if (pixeldrainAccount.getFileSizeLimit() > 0) {
                    maxFileSizeLimit = pixeldrainAccount.getFileSizeLimit();
                }
            } else {
                host = "Pixeldrain.com";
                uploadInvalid();
                return;
            }

            if (file.length() > maxFileSizeLimit) {
                throw new NUMaxFileSizeException(maxFileSizeLimit, file.getName(), host);
            }
            if (file.getName().length() > MAX_NAME_LENGTH) {
                throw new Exception("Pixeldrain accepts file names of at most " + MAX_NAME_LENGTH + " characters");
            }

            uploadInitialising();
            HttpPut httpPut = new HttpPut(uploadUrl(file.getName()));
            httpPut.setHeader("Authorization", pixeldrainAccount.getAuthorizationHeader());
            MonitoredFileEntity entity = createMonitoredFileEntity();
            //The body is the raw file: no multipart encoding (see the API docs).
            entity.setContentType("application/octet-stream");
            httpPut.setEntity(entity);

            NULogger.getLogger().log(Level.INFO, "executing request {0}", httpPut.getRequestLine());
            uploading();
            HttpResponse httpResponse = httpclient.execute(httpPut);
            String responseString = EntityUtils.toString(httpResponse.getEntity());
            NULogger.getLogger().info(httpResponse.getStatusLine().toString());

            gettingLink();
            String fileId = parseFileId(responseString);
            if (fileId == null) {
                NULogger.getLogger().log(Level.INFO, "** Pixeldrain.com ** => Upload was not accepted: {0}", parseError(responseString));
                uploadFailed();
                return;
            }

            downURL = downloadLink(fileId);
            //Deleting needs the API key (DELETE /api/file/{id}): there is no public delete link.
            delURL = UploadStatus.NA.getLocaleSpecificString();
            NULogger.getLogger().log(Level.INFO, "Download link : {0}", downURL);
            uploadFinished();
        } catch (NUException ex) {
            ex.printError();
            uploadInvalid();
        } catch (Exception e) {
            Logger.getLogger(getClass().getName()).log(Level.SEVERE, null, e);
            uploadFailed();
        }
    }
}
