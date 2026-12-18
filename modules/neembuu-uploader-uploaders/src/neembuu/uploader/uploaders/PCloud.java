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
import java.nio.charset.Charset;
import java.util.logging.Level;
import java.util.logging.Logger;
import neembuu.uploader.accounts.PCloudAccount;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.uploaders.NUMaxFileSizeException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpGet;
import neembuu.uploader.httpclient.httprequest.NUHttpPost;
import neembuu.uploader.interfaces.UploadStatus;
import neembuu.uploader.interfaces.UploaderAccountNecessary;
import neembuu.uploader.interfaces.abstractimpl.AbstractUploader;
import neembuu.uploader.utils.NULogger;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.entity.mime.HttpMultipartMode;
import org.apache.http.entity.mime.MultipartEntity;
import org.apache.http.util.EntityUtils;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Uploads to pCloud with the HTTP JSON API (https://docs.pcloud.com/):
 * {@code uploadfile} into the root folder (folderid 0) with the account's
 * auth token, then {@code getfilepublink} for a public download link.
 *
 * @author Neembuu Uploader
 */
@SmallModule(
    exports={PCloud.class,PCloudAccount.class},
    interfaces={Uploader.class,Account.class},
    name="pCloud.com"
)
public class PCloud extends AbstractUploader implements UploaderAccountNecessary {

    PCloudAccount pCloudAccount = (PCloudAccount) getAccountsProvider().getAccount("pCloud.com");

    private final HttpClient httpclient = NUHttpClient.getHttpClient();

    public PCloud() {
        host = "pCloud.com";
        downURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        delURL = UploadStatus.NA.getLocaleSpecificString();
        if (pCloudAccount.loginsuccessful) {
            host = pCloudAccount.username + " | pCloud.com";
        }
    }

    /**
     * Build the URL of the uploadfile call: the file goes into the root
     * folder, a partial upload is not kept and a name conflict renames the
     * new file instead of overwriting the old one.
     */
    static String uploadUrl(String apiHost, String authToken) {
        return "https://" + apiHost + "/uploadfile?auth=" + encode(authToken)
                + "&folderid=0&nopartial=1&renameifexists=1";
    }

    /**
     * Build the URL of the getfilepublink call for a file.
     */
    static String publinkUrl(String apiHost, String authToken, long fileId) {
        return "https://" + apiHost + "/getfilepublink?auth=" + encode(authToken) + "&fileid=" + fileId;
    }

    /**
     * Read the ID of the uploaded file from an uploadfile response.
     * @param json the response body
     * @return the file ID, or -1 if the upload failed or no file was stored
     */
    static long parseUploadedFileId(String json) {
        try {
            JSONObject object = new JSONObject(json);
            if (object.optInt("result", -1) != 0) {
                return -1;
            }
            JSONArray fileIds = object.optJSONArray("fileids");
            if (fileIds != null && fileIds.length() > 0) {
                return fileIds.getLong(0);
            }
            JSONArray metadata = object.optJSONArray("metadata");
            if (metadata != null && metadata.length() > 0) {
                return metadata.getJSONObject(0).optLong("fileid", -1);
            }
            return -1;
        } catch (JSONException ex) {
            return -1;
        }
    }

    /**
     * Read the public link from a getfilepublink response.
     * @param json the response body
     * @return the link, or null if the call failed
     */
    static String parsePublicLink(String json) {
        try {
            JSONObject object = new JSONObject(json);
            if (object.optInt("result", -1) != 0) {
                return null;
            }
            String link = object.optString("link", "");
            return link.isEmpty() ? null : link;
        } catch (JSONException ex) {
            return null;
        }
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (UnsupportedEncodingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Override
    public void run() {
        try {
            if (pCloudAccount.loginsuccessful) {
                host = pCloudAccount.username + " | pCloud.com";
            } else {
                host = "pCloud.com";
                uploadInvalid();
                return;
            }

            long freeSpace = pCloudAccount.getFreeSpace();
            if (freeSpace >= 0 && file.length() > freeSpace) {
                NULogger.getLogger().log(Level.INFO, "** pCloud.com ** => Not enough free space: {0} bytes left", freeSpace);
                throw new NUMaxFileSizeException(freeSpace, file.getName(), host);
            }

            uploadInitialising();
            String apiHost = pCloudAccount.getApiHost();
            String authToken = pCloudAccount.getAuthToken();

            NUHttpPost httpPost = new NUHttpPost(uploadUrl(apiHost, authToken));
            MultipartEntity mpEntity = new MultipartEntity(HttpMultipartMode.BROWSER_COMPATIBLE, null, Charset.forName("UTF-8"));
            //pCloud ignores the field name and takes the name from the part's filename.
            mpEntity.addPart("file", createMonitoredFileBody());
            httpPost.setEntity(mpEntity);

            NULogger.getLogger().info("** pCloud.com ** => Uploading your file now ...");
            uploading();
            HttpResponse httpResponse = httpclient.execute(httpPost);
            String responseString = EntityUtils.toString(httpResponse.getEntity());
            NULogger.getLogger().info(httpResponse.getStatusLine().toString());

            long fileId = parseUploadedFileId(responseString);
            if (fileId < 0) {
                NULogger.getLogger().log(Level.INFO, "** pCloud.com ** => Upload was not accepted: {0}", PCloudAccount.parseError(responseString));
                uploadFailed();
                return;
            }

            gettingLink();
            NUHttpGet httpGet = new NUHttpGet(publinkUrl(apiHost, authToken, fileId));
            httpResponse = httpclient.execute(httpGet);
            responseString = EntityUtils.toString(httpResponse.getEntity());
            String link = parsePublicLink(responseString);
            if (link == null) {
                //The file is stored, but it can not be shared (e.g. 2014: e-mail not verified).
                NULogger.getLogger().log(Level.INFO, "** pCloud.com ** => Could not create the public link: {0}", PCloudAccount.parseError(responseString));
                uploadFailed();
                return;
            }

            downURL = link;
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
