/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.uploaders;

import shashaank.smallmodule.SmallModule;
import neembuu.uploader.interfaces.Uploader;
import neembuu.uploader.interfaces.Account;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import neembuu.uploader.accounts.KeepTwoShareAccount;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.uploaders.NUMaxFileSizeException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpPost;
import neembuu.uploader.interfaces.UploadStatus;
import neembuu.uploader.interfaces.UploaderAccountNecessary;
import neembuu.uploader.interfaces.abstractimpl.AbstractUploader;
import neembuu.uploader.utils.NULogger;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.entity.mime.HttpMultipartMode;
import org.apache.http.entity.mime.MultipartEntity;
import org.apache.http.entity.mime.content.StringBody;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.protocol.HttpContext;
import org.apache.http.util.EntityUtils;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Uploads to Keep2Share with the official API
 * (<a href="https://keep2share.github.io/api/">docs</a>):
 * getUploadFormData gives the upload URL and the signed form fields, then the
 * file is posted there as multipart.
 * @author davidepastore
 */
@SmallModule(
    exports={KeepTwoShare.class,KeepTwoShareAccount.class},
    interfaces={Uploader.class,Account.class},
    name="Keep2Share.cc"
)
public class KeepTwoShare extends AbstractUploader implements UploaderAccountNecessary{

    KeepTwoShareAccount keepTwoShareAccount = (KeepTwoShareAccount) getAccountsProvider().getAccount("Keep2Share.cc");

    /** Link prefix used when the upload answer has an id but no link. */
    static final String FILE_URL_PREFIX = "https://k2s.cc/file/";

    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private HttpContext httpContext = new BasicHttpContext();

    public KeepTwoShare() {
        downURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        delURL = UploadStatus.NA.getLocaleSpecificString();
        host = "Keep2Share.cc";
        if (keepTwoShareAccount.loginsuccessful) {
            host = keepTwoShareAccount.username + " | Keep2Share.cc";
        }
        maxFileSizeLimit = 5242880000l; //5000 MB
    }

    @Override
    public void run() {
        try {
            if (keepTwoShareAccount.loginsuccessful) {
                host = keepTwoShareAccount.username + " | Keep2Share.cc";
            } else {
                host = "Keep2Share.cc";
                uploadInvalid();
                return;
            }

            if (file.length() > maxFileSizeLimit) {
                throw new NUMaxFileSizeException(maxFileSizeLimit, file.getName(), keepTwoShareAccount.getHOSTNAME());
            }
            uploadInitialising();

            NUHttpPost httpPost = new NUHttpPost(KeepTwoShareAccount.API_URL + "getUploadFormData");
            httpPost.setEntity(new StringEntity(buildUploadFormDataRequest(keepTwoShareAccount.getAuthToken()).toString(), ContentType.APPLICATION_JSON));
            HttpResponse httpResponse = httpclient.execute(httpPost, httpContext);
            UploadForm form = parseUploadForm(EntityUtils.toString(httpResponse.getEntity()));
            NULogger.getLogger().log(Level.INFO, "Keep2Share.cc upload URL: {0}", form.formAction);

            httpPost = new NUHttpPost(form.formAction);
            MultipartEntity mpEntity = new MultipartEntity(HttpMultipartMode.BROWSER_COMPATIBLE);
            for (Map.Entry<String, String> field : form.formData.entrySet()) {
                mpEntity.addPart(field.getKey(), new StringBody(field.getValue()));
            }
            mpEntity.addPart(form.fileField, createMonitoredFileBody());
            httpPost.setEntity(mpEntity);

            NULogger.getLogger().log(Level.INFO, "executing request {0}", httpPost.getRequestLine());
            NULogger.getLogger().info("Now uploading your file into Keep2Share.cc");
            uploading();
            httpResponse = httpclient.execute(httpPost, httpContext);
            String responseString = EntityUtils.toString(httpResponse.getEntity());

            gettingLink();
            String downloadlink = parseDownloadLink(responseString);
            NULogger.getLogger().log(Level.INFO, "Download link : {0}", downloadlink);
            downURL = downloadlink;

            uploadFinished();
        } catch(NUException ex){
            ex.printError();
            uploadInvalid();
        } catch (Exception e) {
            NULogger.getLogger().log(Level.SEVERE, "Keep2Share.cc exception: {0}", e);
            uploadFailed();
        }
    }

    /** What getUploadFormData returns. */
    static final class UploadForm {
        final String formAction;
        final String fileField;
        final Map<String, String> formData;

        UploadForm(String formAction, String fileField, Map<String, String> formData) {
            this.formAction = formAction;
            this.fileField = fileField;
            this.formData = formData;
        }
    }

    /**
     * Build the body of getUploadFormData: upload to the root folder.
     * @param authToken the auth_token from login.
     * @return the JSON body.
     */
    static JSONObject buildUploadFormDataRequest(String authToken) throws JSONException {
        JSONObject request = new JSONObject();
        request.put("auth_token", authToken);
        request.put("parent_id", "/");
        return request;
    }

    /**
     * Read the answer of getUploadFormData.
     * @param response the answer text.
     * @return the upload URL, the name of the file field and the other fields.
     * @throws Exception if the API answered an error or a field is missing.
     */
    static UploadForm parseUploadForm(String response) throws Exception {
        JSONObject answer = new JSONObject(response);
        if (!KeepTwoShareAccount.isSuccess(answer)) {
            throw new Exception("Keep2Share.cc getUploadFormData error " + KeepTwoShareAccount.getErrorCode(answer)
                    + ": " + answer.optString("message"));
        }
        String formAction = answer.optString("form_action", "");
        String fileField = answer.optString("file_field", "");
        JSONObject data = answer.optJSONObject("form_data");
        if (formAction.isEmpty() || fileField.isEmpty() || data == null) {
            throw new Exception("Keep2Share.cc getUploadFormData answer incomplete: " + response);
        }
        Map<String, String> formData = new LinkedHashMap<String, String>();
        Iterator<?> keys = data.keys();
        while (keys.hasNext()) {
            String key = keys.next().toString();
            formData.put(key, String.valueOf(data.get(key)));
        }
        return new UploadForm(formAction, fileField, formData);
    }

    /**
     * Read the download link from the upload answer, e.g.
     * {"status":"success","success":true,"status_code":200,"user_file_id":"...","link":"https://k2s.cc/file/..."}.
     * @param response the answer text.
     * @return the download link.
     * @throws Exception if the upload failed.
     */
    static String parseDownloadLink(String response) throws Exception {
        JSONObject answer = new JSONObject(response);
        boolean ok = KeepTwoShareAccount.isSuccess(answer) || answer.optBoolean("success", false);
        if (!ok) {
            throw new Exception("Keep2Share.cc upload error: " + response);
        }
        String link = answer.optString("link", "");
        if (!link.isEmpty()) {
            return link;
        }
        String id = answer.optString("user_file_id", "");
        if (id.isEmpty()) {
            throw new Exception("Keep2Share.cc upload answer without link: " + response);
        }
        return FILE_URL_PREFIX + id;
    }

}
