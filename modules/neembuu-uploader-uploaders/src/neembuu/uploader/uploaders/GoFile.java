/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.uploaders;

import shashaank.smallmodule.SmallModule;
import neembuu.uploader.interfaces.Uploader;
import neembuu.uploader.interfaces.Account;
import java.util.logging.Level;
import java.util.logging.Logger;
import neembuu.uploader.accounts.GoFileAccount;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.uploaders.NUMaxFileSizeException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpPost;
import neembuu.uploader.interfaces.UploadStatus;
import neembuu.uploader.interfaces.abstractimpl.AbstractUploader;
import neembuu.uploader.utils.NULogger;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.entity.mime.HttpMultipartMode;
import org.apache.http.entity.mime.MultipartEntity;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.protocol.HttpContext;
import org.apache.http.util.EntityUtils;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Gofile.io, through its public API (https://gofile.io/api).
 * <p>
 * Anonymous uploads create a guest account and a new public folder on the
 * fly; with a GoFile.io account (API token as password) the file goes to a
 * new public folder of that account. The download link is the folder page.
 * Gofile has no per-file size limit.
 */
@SmallModule(
    exports={GoFile.class,GoFileAccount.class},
    interfaces={Uploader.class,Account.class},
    name="GoFile.io"
)
public class GoFile extends AbstractUploader{

    /**
     * Upload endpoint: the upload fleet picks the closest region by itself.
     */
    static final String UPLOAD_URL = "https://upload.gofile.io/uploadfile";

    GoFileAccount goFileAccount = (GoFileAccount) getAccountsProvider().getAccount("GoFile.io");

    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private final HttpContext httpContext = new BasicHttpContext();
    private HttpResponse httpResponse;
    private NUHttpPost httpPost;
    private String responseString;

    private String downloadlink = "";
    private String deletelink = "";

    public GoFile() {
        downURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        delURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        host = "GoFile.io";
        if (isLoggedIn()) {
            host = goFileAccount.username + " | GoFile.io";
        }
        maxFileSizeLimit = Long.MAX_VALUE; // No per-file limit
    }

    private boolean isLoggedIn() {
        return goFileAccount != null && goFileAccount.loginsuccessful;
    }

    /**
     * Read the download page from the JSON the upload server returns, e.g.
     * {"status":"ok","data":{"downloadPage":"https://gofile.io/d/x7k2p9Qm",...}}.
     * @param response the upload response
     * @return the download page
     * @throws Exception if the upload failed: Gofile answers
     * {"status":"error-..."}, sometimes with an explanation in "data"
     */
    static String parseDownloadPage(String response) throws Exception {
        JSONObject json;
        try {
            json = new JSONObject(response);
        } catch (JSONException e) {
            throw new Exception("Unexpected GoFile.io upload response: " + response);
        }

        String status = json.optString("status");
        if (!"ok".equals(status)) {
            String message = status.isEmpty() ? "no status" : status;
            String explanation = json.optString("data");
            if (json.opt("data") instanceof String && !explanation.isEmpty()) {
                message += ": " + explanation;
            }
            throw new Exception("GoFile.io upload failed (" + message + ")");
        }

        JSONObject data = json.optJSONObject("data");
        String downloadPage = data == null ? "" : data.optString("downloadPage");
        if (downloadPage.isEmpty()) {
            throw new Exception("No download page in the GoFile.io upload response: " + response);
        }
        return downloadPage;
    }

    @Override
    public void run() {
        try {
            if (file.length() > maxFileSizeLimit) {
                throw new NUMaxFileSizeException(maxFileSizeLimit, file.getName(), host);
            }
            uploadInitialising();

            httpPost = new NUHttpPost(UPLOAD_URL);
            if (isLoggedIn()) {
                httpPost.setHeader("Authorization", "Bearer " + goFileAccount.getToken());
            }

            MultipartEntity mpEntity = new MultipartEntity(HttpMultipartMode.BROWSER_COMPATIBLE);
            mpEntity.addPart("file", createMonitoredFileBody());
            httpPost.setEntity(mpEntity);

            NULogger.getLogger().log(Level.INFO, "executing request {0}", httpPost.getRequestLine());
            NULogger.getLogger().info("Now uploading your file into GoFile.io");
            uploading();
            httpResponse = httpclient.execute(httpPost, httpContext);
            responseString = EntityUtils.toString(httpResponse.getEntity());

            gettingLink();
            downloadlink = parseDownloadPage(responseString);
            deletelink = UploadStatus.NA.getLocaleSpecificString();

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
