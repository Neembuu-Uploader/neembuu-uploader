/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.uploaders;

import shashaank.smallmodule.SmallModule;
import neembuu.uploader.interfaces.Uploader;
import neembuu.uploader.interfaces.Account;
import java.util.logging.Level;
import neembuu.uploader.accounts.HitFileAccount;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.uploaders.NUMaxFileSizeException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpPost;
import neembuu.uploader.interfaces.UploadStatus;
import neembuu.uploader.interfaces.abstractimpl.AbstractUploader;
import neembuu.uploader.utils.NULogger;
import org.apache.http.HttpResponse;
import org.apache.http.client.CookieStore;
import org.apache.http.client.HttpClient;
import org.apache.http.client.protocol.ClientContext;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.entity.mime.HttpMultipartMode;
import org.apache.http.entity.mime.MultipartEntity;
import org.apache.http.entity.mime.content.StringBody;
import org.apache.http.impl.client.BasicCookieStore;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.protocol.HttpContext;
import org.apache.http.util.EntityUtils;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Uploads to HitFile the way its upload page does: ask app.hitfile.net/api
 * for an upload server (/upload/urls), then post the file there with
 * apptype fd2 and, for logged-in users, the id from /user/app/id.
 * Anonymous uploads are allowed.
 * @author Paralytic
 * @author davidepastore
 */
@SmallModule(
    exports={HitFile.class,HitFileAccount.class},
    interfaces={Uploader.class,Account.class},
    name="HitFile.net"
)
public class HitFile extends AbstractUploader{

    HitFileAccount hitFileAccount = (HitFileAccount) getAccountsProvider().getAccount("HitFile.net");

    /** The apptype the site sends for HitFile uploads. */
    static final String APPTYPE = "fd2";

    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private HttpContext httpContext = new BasicHttpContext();

    public HitFile() {
        downURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        delURL = UploadStatus.NA.getLocaleSpecificString();
        host = "HitFile.net";
        if (hitFileAccount.loginsuccessful) {
            host = hitFileAccount.username + " | HitFile.net";
        }
        maxFileSizeLimit = 107374182400l; //100 GB, as the site advertises
    }

    @Override
    public void run() {
        try {
            String userId = "";
            if (hitFileAccount.loginsuccessful) {
                host = hitFileAccount.username + " | HitFile.net";
                httpContext = hitFileAccount.getHttpContext();
                userId = hitFileAccount.fetchAppId(httpContext);
            } else {
                host = "HitFile.net";
                CookieStore cookieStore = new BasicCookieStore();
                httpContext.setAttribute(ClientContext.COOKIE_STORE, cookieStore);
            }

            if (file.length() > maxFileSizeLimit) {
                throw new NUMaxFileSizeException(maxFileSizeLimit, file.getName(), hitFileAccount.getHOSTNAME());
            }
            uploadInitialising();

            NUHttpPost httpPost = new NUHttpPost(HitFileAccount.API_URL + "/upload/urls");
            httpPost.setEntity(new StringEntity("{\"count\":1}", ContentType.APPLICATION_JSON));
            HttpResponse httpResponse = httpclient.execute(httpPost, httpContext);
            String uploadURL = parseUploadUrl(EntityUtils.toString(httpResponse.getEntity()));
            NULogger.getLogger().log(Level.INFO, "HitFile.net upload URL: {0}", uploadURL);

            httpPost = new NUHttpPost(uploadURL);
            MultipartEntity mpEntity = new MultipartEntity(HttpMultipartMode.BROWSER_COMPATIBLE);
            mpEntity.addPart("apptype", new StringBody(APPTYPE));
            mpEntity.addPart("folder_id", new StringBody("0"));
            // Guests send no user_id at all: the site leaves it null, and an
            // empty value is rejected with "Invalid user_id format".
            if (userId != null && !userId.isEmpty()) {
                mpEntity.addPart("user_id", new StringBody(userId));
            }
            mpEntity.addPart("Filedata", createMonitoredFileBody());
            httpPost.setEntity(mpEntity);

            NULogger.getLogger().log(Level.INFO, "executing request {0}", httpPost.getRequestLine());
            NULogger.getLogger().info("Now uploading your file into HitFile.net");
            uploading();
            // The site sends the file without cookies: user_id says who the owner is.
            HttpContext uploadContext = new BasicHttpContext();
            uploadContext.setAttribute(ClientContext.COOKIE_STORE, new BasicCookieStore());
            httpResponse = httpclient.execute(httpPost, uploadContext);
            String responseString = EntityUtils.toString(httpResponse.getEntity());

            gettingLink();
            NULogger.getLogger().log(Level.INFO, "responseString : {0}", responseString);
            String downloadlink = buildDownloadLink(parseFileId(responseString));
            NULogger.getLogger().log(Level.INFO, "Download link : {0}", downloadlink);
            downURL = downloadlink;

            uploadFinished();
        } catch(NUException ex){
            ex.printError();
            uploadInvalid();
        } catch (Exception e) {
            NULogger.getLogger().log(Level.SEVERE, "HitFile.net exception: {0}", e);
            uploadFailed();
        }
    }

    /**
     * Read the upload server from the answer of /upload/urls,
     * e.g. {"urls":["https:\/\/s326.hitfile.net\/uploadfile"]}.
     * @param response the answer text.
     * @return the first URL.
     * @throws Exception if there is none.
     */
    static String parseUploadUrl(String response) throws Exception {
        JSONObject answer = new JSONObject(response);
        JSONArray urls = answer.optJSONArray("urls");
        if (urls == null || urls.length() == 0 || urls.optString(0, "").isEmpty()) {
            throw new Exception("HitFile.net: no upload URL in " + response);
        }
        return urls.getString(0);
    }

    /**
     * Read the file id from the upload answer, e.g. {"result":true,"id":"abc123"}.
     * Errors look like {"result":false,"message":"..."}.
     * @param response the answer text.
     * @return the file id.
     * @throws Exception if the upload failed.
     */
    static String parseFileId(String response) throws Exception {
        JSONObject answer = new JSONObject(response);
        if (answer.has("result") && !answer.optBoolean("result", false)) {
            throw new Exception("HitFile.net upload error: " + answer.optString("message"));
        }
        String id = answer.optString("id", "");
        if (id.isEmpty()) {
            throw new Exception("HitFile.net: no file id in " + response);
        }
        return id;
    }

    /**
     * @param fileId the file id.
     * @return the download link, e.g. https://hitfile.net/abc123 (HitFile links have no .html).
     */
    static String buildDownloadLink(String fileId) {
        return "https://hitfile.net/" + fileId;
    }

}
