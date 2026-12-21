/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.uploaders;

import shashaank.smallmodule.SmallModule;
import neembuu.uploader.interfaces.Uploader;
import neembuu.uploader.interfaces.Account;
import java.net.URI;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import neembuu.uploader.accounts.KrakenfilesAccount;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.uploaders.NUMaxFileSizeException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpGet;
import neembuu.uploader.httpclient.httprequest.NUHttpPost;
import neembuu.uploader.interfaces.UploadStatus;
import neembuu.uploader.interfaces.abstractimpl.AbstractUploader;
import neembuu.uploader.utils.NULogger;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.entity.mime.HttpMultipartMode;
import org.apache.http.entity.mime.MultipartEntity;
import org.apache.http.entity.mime.content.StringBody;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.protocol.HttpContext;
import org.apache.http.util.EntityUtils;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Krakenfiles.com, through its public API
 * (https://krakenfiles.com/developers/api/upload).
 * <p>
 * Every upload asks GET /api/server/available for an upload server and a
 * one-time serverAccessToken, then posts the file there. Anonymous uploads
 * are limited to 1 GB; with a Krakenfiles.com account (API token as
 * password) the file goes to the account and the limit is 5 GB. The
 * download link is the file page the upload server answers with; the API
 * gives no delete link.
 */
@SmallModule(
    exports={Krakenfiles.class,KrakenfilesAccount.class},
    interfaces={Uploader.class,Account.class},
    name="Krakenfiles.com"
)
public class Krakenfiles extends AbstractUploader{

    static final String SERVER_URL = "https://krakenfiles.com/api/server/available";

    /**
     * Limits from https://krakenfiles.com/premium: 1 GB without an account,
     * 5 GB for registered users (premium plans allow 10-15 GB, but the API
     * does not say which plan an account has).
     */
    static final long MAX_FILE_SIZE = 1073741824L; // 1 GB
    static final long MAX_FILE_SIZE_ACCOUNT = 5368709120L; // 5 GB

    /**
     * Upload servers live on krakencloud.net (the docs show krakenfiles.com):
     * the account token is only sent to those hosts.
     */
    private static final Pattern UPLOAD_HOST =
            Pattern.compile("([a-z0-9-]+\\.)*(krakencloud\\.net|krakenfiles\\.com)");

    /**
     * A file page, e.g. https://krakenfiles.com/view/45A55526de/file.html.
     */
    private static final Pattern FILE_PAGE =
            Pattern.compile("https?://(www\\.)?krakenfiles\\.com/view/\\S+");

    KrakenfilesAccount krakenfilesAccount = (KrakenfilesAccount) getAccountsProvider().getAccount("Krakenfiles.com");

    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private final HttpContext httpContext = new BasicHttpContext();
    private HttpResponse httpResponse;
    private NUHttpGet httpGet;
    private NUHttpPost httpPost;
    private String responseString;

    private String downloadlink = "";
    private String deletelink = "";

    public Krakenfiles() {
        downURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        delURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        host = "Krakenfiles.com";
        maxFileSizeLimit = MAX_FILE_SIZE;
        if (isLoggedIn()) {
            host = krakenfilesAccount.username + " | Krakenfiles.com";
            maxFileSizeLimit = MAX_FILE_SIZE_ACCOUNT;
        }
    }

    private boolean isLoggedIn() {
        return krakenfilesAccount != null && krakenfilesAccount.loginsuccessful;
    }

    /**
     * Read the upload server URL and its one-time token from the answer of
     * /api/server/available, e.g.
     * {"status":200,"data":{"url":"https://hs6.krakencloud.net/api/file","serverAccessToken":"..."}}.
     * @param response the API response
     * @return the upload URL and the serverAccessToken, in this order
     * @throws Exception if no server is available
     * ({"status":500,"data":{"message":"No available servers..."}}), the
     * response is not valid or the URL is not a Krakenfiles server
     */
    static String[] parseUploadServer(String response) throws Exception {
        JSONObject data = readData(response, "server request");
        String url = data.optString("url");
        String serverAccessToken = data.optString("serverAccessToken");
        if (url.isEmpty() || serverAccessToken.isEmpty()) {
            throw new Exception("No upload server in the Krakenfiles.com response: " + response);
        }
        if (!isUploadServerUrl(url)) {
            throw new Exception("Unexpected Krakenfiles.com upload server: " + url);
        }
        return new String[]{url, serverAccessToken};
    }

    /**
     * @param url the upload URL given by /api/server/available
     * @return true for an https URL on krakencloud.net or krakenfiles.com
     */
    static boolean isUploadServerUrl(String url) {
        try {
            URI uri = new URI(url);
            return "https".equalsIgnoreCase(uri.getScheme())
                    && uri.getHost() != null
                    && UPLOAD_HOST.matcher(uri.getHost().toLowerCase()).matches();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Read the file page from the answer of the upload server, e.g.
     * {"status":200,"data":{"url":"https://krakenfiles.com/view/45A55526de/file.html","hash":"45A55526de",...}}.
     * @param response the upload response
     * @return the file page
     * @throws Exception if the upload failed, e.g.
     * {"status":500,"data":{"message":"serverAccessToken has already been used"}}
     */
    static String parseDownloadLink(String response) throws Exception {
        JSONObject data = readData(response, "upload");
        String url = data.optString("url");
        if (!FILE_PAGE.matcher(url).matches()) {
            throw new Exception("No file page in the Krakenfiles.com upload response: " + response);
        }
        return url;
    }

    /**
     * Check the status of a Krakenfiles API response and return its data.
     * Errors come as {"status":500,"data":{"message":"..."}} or, for
     * authentication errors, as {"message":"..."}.
     */
    private static JSONObject readData(String response, String what) throws Exception {
        JSONObject json;
        try {
            json = new JSONObject(response);
        } catch (JSONException e) {
            throw new Exception("Unexpected Krakenfiles.com " + what + " response: " + response);
        } catch (NullPointerException e) {
            throw new Exception("Empty Krakenfiles.com " + what + " response");
        }

        JSONObject data = json.optJSONObject("data");
        if (json.optInt("status") != 200 || data == null) {
            String message = json.optString("message");
            if (message.isEmpty() && data != null) {
                message = data.optString("message");
            }
            if (message.isEmpty()) {
                message = "status " + json.opt("status");
            }
            throw new Exception("Krakenfiles.com " + what + " failed (" + message + ")");
        }
        return data;
    }

    @Override
    public void run() {
        try {
            if (file.length() > maxFileSizeLimit) {
                throw new NUMaxFileSizeException(maxFileSizeLimit, file.getName(), host);
            }
            uploadInitialising();

            httpGet = new NUHttpGet(SERVER_URL);
            httpGet.setHeader("Accept", "application/json");
            httpResponse = httpclient.execute(httpGet, httpContext);
            responseString = EntityUtils.toString(httpResponse.getEntity());
            String[] uploadServer = parseUploadServer(responseString);

            httpPost = new NUHttpPost(uploadServer[0]);
            httpPost.setHeader("Accept", "application/json");
            if (isLoggedIn()) {
                httpPost.setHeader("X-AUTH-TOKEN", krakenfilesAccount.getToken());
            }
            MultipartEntity mpEntity = new MultipartEntity(HttpMultipartMode.BROWSER_COMPATIBLE);
            mpEntity.addPart("serverAccessToken", new StringBody(uploadServer[1]));
            mpEntity.addPart("file", createMonitoredFileBody());
            httpPost.setEntity(mpEntity);

            NULogger.getLogger().log(Level.INFO, "executing request {0}", httpPost.getRequestLine());
            NULogger.getLogger().info("Now uploading your file into Krakenfiles.com");
            uploading();
            httpResponse = httpclient.execute(httpPost, httpContext);
            responseString = EntityUtils.toString(httpResponse.getEntity());

            gettingLink();
            downloadlink = parseDownloadLink(responseString);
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
