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
import java.util.regex.Pattern;
import neembuu.uploader.accounts.CatboxAccount;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.uploaders.NUFileExtensionException;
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
import org.apache.http.entity.mime.content.StringBody;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.protocol.HttpContext;
import org.apache.http.util.EntityUtils;

/**
 * Catbox.moe, through its public API (https://catbox.moe/tools.php).
 * <p>
 * Anonymous uploads are kept until 2 years of inactivity; with a Catbox.moe
 * account (userhash as password) they are permanent and can be managed from
 * the account. The API answers with the file URL as plain text.
 */
@SmallModule(
    exports={Catbox.class,CatboxAccount.class},
    interfaces={Uploader.class,Account.class},
    name="Catbox.moe"
)
public class Catbox extends AbstractUploader{

    static final String API_URL = "https://catbox.moe/user/api.php";

    static final long MAX_FILE_SIZE = 209715200L; // 200 MB
    static final long MAX_GIF_SIZE = 20971520L; // 20 MB, see https://catbox.moe/faq.php

    /**
     * File types Catbox (and Litterbox) do not accept: .exe, .scr, .cpl,
     * .doc* and .jar (https://catbox.moe/faq.php).
     */
    private static final Pattern BANNED_EXTENSION =
            Pattern.compile(".*\\.(exe|scr|cpl|jar|doc[^.]*)$", Pattern.CASE_INSENSITIVE);

    /**
     * A file URL, e.g. https://files.catbox.moe/abc123.png.
     */
    private static final Pattern FILE_URL =
            Pattern.compile("https://([a-z0-9-]+\\.)*catbox\\.moe/\\S+");

    CatboxAccount catboxAccount = (CatboxAccount) getAccountsProvider().getAccount("Catbox.moe");

    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private final HttpContext httpContext = new BasicHttpContext();
    private HttpResponse httpResponse;
    private NUHttpPost httpPost;
    private String responseString;

    private String downloadlink = "";
    private String deletelink = "";

    public Catbox() {
        downURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        delURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        host = "Catbox.moe";
        if (isLoggedIn()) {
            host = catboxAccount.username + " | Catbox.moe";
        }
        maxFileSizeLimit = MAX_FILE_SIZE;
    }

    private boolean isLoggedIn() {
        return catboxAccount != null && catboxAccount.loginsuccessful;
    }

    /**
     * @param fileName the name of the file to upload
     * @return false for the file types Catbox does not accept
     */
    static boolean isAllowedFileName(String fileName) {
        return !BANNED_EXTENSION.matcher(fileName).matches();
    }

    /**
     * @param fileName the name of the file to upload
     * @return the size limit for this file: GIFs are limited to 20 MB
     */
    static long maxFileSizeFor(String fileName) {
        return fileName.toLowerCase().endsWith(".gif") ? MAX_GIF_SIZE : MAX_FILE_SIZE;
    }

    /**
     * Read the file URL the API answers with, as plain text.
     * @param response the upload response
     * @return the file URL, or null if the response is an error message
     */
    static String parseFileUrl(String response) {
        if (response == null) {
            return null;
        }
        String url = response.trim();
        return FILE_URL.matcher(url).matches() ? url : null;
    }

    @Override
    public void run() {
        try {
            maxFileSizeLimit = maxFileSizeFor(file.getName());
            if (file.length() > maxFileSizeLimit) {
                throw new NUMaxFileSizeException(maxFileSizeLimit, file.getName(), host);
            }
            if (!isAllowedFileName(file.getName())) {
                throw new NUFileExtensionException(file.getName(), host);
            }
            uploadInitialising();

            httpPost = new NUHttpPost(API_URL);
            MultipartEntity mpEntity = new MultipartEntity(HttpMultipartMode.BROWSER_COMPATIBLE);
            mpEntity.addPart("reqtype", new StringBody("fileupload"));
            if (isLoggedIn()) {
                mpEntity.addPart("userhash", new StringBody(catboxAccount.getUserhash()));
            }
            mpEntity.addPart("fileToUpload", createMonitoredFileBody());
            httpPost.setEntity(mpEntity);

            NULogger.getLogger().log(Level.INFO, "executing request {0}", httpPost.getRequestLine());
            NULogger.getLogger().info("Now uploading your file into Catbox.moe");
            uploading();
            httpResponse = httpclient.execute(httpPost, httpContext);
            responseString = EntityUtils.toString(httpResponse.getEntity());

            gettingLink();
            downloadlink = parseFileUrl(responseString);
            if (downloadlink == null) {
                throw new Exception("Catbox.moe upload failed (" + httpResponse.getStatusLine() + "): " + responseString);
            }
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
