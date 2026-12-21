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
import neembuu.uploader.accounts.FilesFmAccount;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.uploaders.NUFileExtensionException;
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
 * Files.fm, through its public API (https://files.fm/api/docs/).
 * <p>
 * Every upload goes to a new folder that anyone with the link can open:
 * api/get_upload_id.php creates it and returns its hash, its add key and its
 * edit (delete) key; the file is then posted to api/file/upload with the add
 * key. Anonymous folders are deleted by Files.fm after about one month. With a
 * Files.fm account (username or e-mail and password) the folder is created in
 * the account. The download link is the file page; the delete link is the
 * folder's edit link, which opens the folder with the rights to delete it.
 */
@SmallModule(
    exports={FilesFm.class,FilesFmAccount.class},
    interfaces={Uploader.class,Account.class},
    name="Files.fm"
)
public class FilesFm extends AbstractUploader{

    static final String CREATE_FOLDER_URL = "https://api.files.fm/api/get_upload_id.php";
    static final String UPLOAD_URL = "https://api.files.fm/api/file/upload";
    static final String WEB_URL = "https://files.fm";

    /**
     * 5 GB: the limit of the site without an account and of free accounts
     * (https://files.fm/api/docs/filesfm_api_v2.md, "Documented file-size limits").
     */
    static final long MAX_FILE_SIZE = 5368709120L;

    /**
     * Files.fm refuses names with a double extension, e.g. invoice.pdf.exe
     * (upload error 491).
     */
    private static final Pattern DOUBLE_EXTENSION =
            Pattern.compile(".+\\.[a-z]{2,4}\\.(exe|scr|com|bat|cmd|pif)$", Pattern.CASE_INSENSITIVE);

    /**
     * Folder and file hashes and keys: letters and digits.
     */
    private static final Pattern HASH = Pattern.compile("[A-Za-z0-9]+");

    FilesFmAccount filesFmAccount = (FilesFmAccount) getAccountsProvider().getAccount("Files.fm");

    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private final HttpContext httpContext = new BasicHttpContext();
    private HttpResponse httpResponse;
    private NUHttpGet httpGet;
    private NUHttpPost httpPost;
    private String responseString;

    private String downloadlink = "";
    private String deletelink = "";

    public FilesFm() {
        downURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        delURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        host = "Files.fm";
        if (isLoggedIn()) {
            host = filesFmAccount.username + " | Files.fm";
        }
        maxFileSizeLimit = MAX_FILE_SIZE;
    }

    private boolean isLoggedIn() {
        return filesFmAccount != null && filesFmAccount.loginsuccessful;
    }

    /**
     * A folder created by get_upload_id.php.
     */
    static final class Folder {
        final String hash;
        final String addKey;
        final String deleteKey;

        Folder(String hash, String addKey, String deleteKey) {
            this.hash = hash;
            this.addKey = addKey;
            this.deleteKey = deleteKey;
        }
    }

    /**
     * @param fileName the name of the file to upload
     * @return false for the names Files.fm refuses, e.g. invoice.pdf.exe
     */
    static boolean isAllowedFileName(String fileName) {
        return !DOUBLE_EXTENSION.matcher(fileName).matches();
    }

    /**
     * @return the URL that creates a new folder anyone with the link can open
     */
    static String createFolderUrl() {
        return CREATE_FOLDER_URL + "?access_type=LINK";
    }

    /**
     * @param folderHash the folder hash
     * @return the public folder page, e.g. https://files.fm/u/64fjrm8jgb4d8m86
     */
    static String folderUrl(String folderHash) {
        return WEB_URL + "/u/" + folderHash;
    }

    /**
     * @param fileHash the file hash
     * @return the public file page, e.g. https://files.fm/f/cmr9v7bbf7r3hara
     */
    static String fileUrl(String fileHash) {
        return WEB_URL + "/f/" + fileHash;
    }

    /**
     * @param folderHash the folder hash
     * @param deleteKey the folder edit (delete) key
     * @return the folder's edit link, which opens the folder with the rights
     * to delete it
     */
    static String editUrl(String folderHash, String deleteKey) {
        return folderUrl(folderHash) + "?k=" + deleteKey;
    }

    private static JSONObject parseJson(String response, String what) throws Exception {
        try {
            return new JSONObject(response);
        } catch (JSONException e) {
            throw new Exception("Unexpected Files.fm " + what + " response: " + response);
        }
    }

    private static String hashField(JSONObject json, String name) {
        Object value = json.opt(name);
        if (!(value instanceof String) || !HASH.matcher((String) value).matches()) {
            return null;
        }
        return (String) value;
    }

    /**
     * Read the new folder from the get_upload_id.php response, e.g.
     * {"hash":"64fjrm8jgb4d8m86","delete_key":"0a49...","add_key":"7edd...",
     * "UserID":"null","FolderName":"2026-12-21_64fjrm8jgb4d8m86","UploadID":"298761676"}.
     * @param response the response
     * @return the folder
     * @throws Exception if the response has no folder hash or add key
     */
    static Folder parseFolder(String response) throws Exception {
        JSONObject json = parseJson(response, "folder");
        String hash = hashField(json, "hash");
        String addKey = hashField(json, "add_key");
        if (hash == null || addKey == null) {
            throw new Exception("Files.fm did not create a folder: " + response);
        }
        return new Folder(hash, addKey, hashField(json, "delete_key"));
    }

    /**
     * Read the file hash from the api/file/upload response, e.g.
     * {"file_hash":"p4s7u2w9x3y6z8ab","file_delete_key":"","file_name":"notes.txt",...}.
     * @param response the response
     * @return the file hash
     * @throws Exception if the response has no file hash or no file name: the
     * API answers with a file hash but "file_name":null when it got no file
     */
    static String parseFileHash(String response) throws Exception {
        JSONObject json = parseJson(response, "upload");
        String fileHash = hashField(json, "file_hash");
        if (fileHash == null || !(json.opt("file_name") instanceof String)) {
            throw new Exception("Files.fm did not store the file: " + response);
        }
        return fileHash;
    }

    /**
     * @param statusCode the HTTP status of the upload response
     * @return what an error status of api/file/upload means, or null for 200
     */
    static String uploadError(int statusCode) {
        switch (statusCode) {
            case 200: return null;
            case 401: return "not authorized";
            case 405: return "upload not permitted (wrong folder or add key)";
            case 490: return "virus detected";
            case 491: return "file name has a double extension";
            case 492: return "folder size limit exceeded";
            case 493: return "file size limit exceeded";
            case 494: return "partial upload";
            default: return "HTTP " + statusCode;
        }
    }

    @Override
    public void run() {
        try {
            if (file.length() > maxFileSizeLimit) {
                throw new NUMaxFileSizeException(maxFileSizeLimit, file.getName(), host);
            }
            if (!isAllowedFileName(file.getName())) {
                throw new NUFileExtensionException(file.getName(), host);
            }
            uploadInitialising();

            httpGet = new NUHttpGet(createFolderUrl());
            if (isLoggedIn()) {
                httpGet.setHeader("Authorization", filesFmAccount.getAuthorization());
            }
            NULogger.getLogger().log(Level.INFO, "executing request {0}", httpGet.getRequestLine());
            httpResponse = httpclient.execute(httpGet, httpContext);
            responseString = EntityUtils.toString(httpResponse.getEntity());
            Folder folder = parseFolder(responseString);
            NULogger.getLogger().log(Level.INFO, "Files.fm folder: {0}", folder.hash);

            httpPost = new NUHttpPost(UPLOAD_URL);
            MultipartEntity mpEntity = new MultipartEntity(HttpMultipartMode.BROWSER_COMPATIBLE);
            mpEntity.addPart("folder_hash", new StringBody(folder.hash));
            mpEntity.addPart("folder_upload_key", new StringBody(folder.addKey));
            mpEntity.addPart("file", createMonitoredFileBody());
            httpPost.setEntity(mpEntity);

            NULogger.getLogger().log(Level.INFO, "executing request {0}", httpPost.getRequestLine());
            NULogger.getLogger().info("Now uploading your file into Files.fm");
            uploading();
            httpResponse = httpclient.execute(httpPost, httpContext);
            int statusCode = httpResponse.getStatusLine().getStatusCode();
            responseString = httpResponse.getEntity() == null ? "" : EntityUtils.toString(httpResponse.getEntity());
            NULogger.getLogger().log(Level.INFO, "Files.fm upload response: {0} {1}",
                    new Object[]{httpResponse.getStatusLine(), responseString});

            if (statusCode == 491) {
                throw new NUFileExtensionException(file.getName(), host);
            }
            if (statusCode == 493) {
                throw new NUMaxFileSizeException(maxFileSizeLimit, file.getName(), host);
            }
            String error = uploadError(statusCode);
            if (error != null) {
                throw new Exception("Files.fm upload failed (" + error + "): " + responseString);
            }

            gettingLink();
            downloadlink = fileUrl(parseFileHash(responseString));
            deletelink = folder.deleteKey == null
                    ? UploadStatus.NA.getLocaleSpecificString()
                    : editUrl(folder.hash, folder.deleteKey);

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
