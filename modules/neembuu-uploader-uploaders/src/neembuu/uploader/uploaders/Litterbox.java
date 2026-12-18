/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.uploaders;

import shashaank.smallmodule.SmallModule;
import neembuu.uploader.interfaces.Uploader;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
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
 * Litterbox (litterbox.catbox.moe), Catbox's temporary file storage, through
 * its public API (https://litterbox.catbox.moe/tools.php).
 * <p>
 * All uploads are anonymous and expire after {@link #DEFAULT_TIME}. The API
 * answers with the file URL as plain text.
 */
@SmallModule(
    exports={Litterbox.class},
    interfaces={Uploader.class},
    name="Litterbox.Catbox.moe"
)
public class Litterbox extends AbstractUploader{

    static final String API_URL = "https://litterbox.catbox.moe/resources/internals/api.php";

    /**
     * How long uploads are kept: one of 1h, 12h, 24h and 72h.
     */
    static final String DEFAULT_TIME = "72h";

    static final long MAX_FILE_SIZE = 1048576000L; // 1 GB (1000 MB)

    /**
     * File types Litterbox does not accept: .exe, .scr, .cpl, .doc* and .jar
     * (https://litterbox.catbox.moe/faq.php).
     */
    private static final Pattern BANNED_EXTENSION =
            Pattern.compile(".*\\.(exe|scr|cpl|jar|doc[^.]*)$", Pattern.CASE_INSENSITIVE);

    /**
     * A file URL, e.g. https://litter.catbox.moe/abc123.png.
     */
    private static final Pattern FILE_URL =
            Pattern.compile("https://([a-z0-9-]+\\.)*catbox\\.moe/\\S+");

    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private final HttpContext httpContext = new BasicHttpContext();
    private HttpResponse httpResponse;
    private NUHttpPost httpPost;
    private String responseString;

    private String downloadlink = "";
    private String deletelink = "";

    public Litterbox() {
        downURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        delURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        host = "Litterbox.Catbox.moe";
        maxFileSizeLimit = MAX_FILE_SIZE;
    }

    /**
     * @param time how long the upload is kept
     * @return true if the API accepts it: 1h, 12h, 24h or 72h
     */
    static boolean isValidTime(String time) {
        return "1h".equals(time) || "12h".equals(time) || "24h".equals(time) || "72h".equals(time);
    }

    /**
     * @param fileName the name of the file to upload
     * @return false for the file types Litterbox does not accept
     */
    static boolean isAllowedFileName(String fileName) {
        return !BANNED_EXTENSION.matcher(fileName).matches();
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
            mpEntity.addPart("time", new StringBody(DEFAULT_TIME));
            mpEntity.addPart("fileToUpload", createMonitoredFileBody());
            httpPost.setEntity(mpEntity);

            NULogger.getLogger().log(Level.INFO, "executing request {0}", httpPost.getRequestLine());
            NULogger.getLogger().info("Now uploading your file into Litterbox.Catbox.moe");
            uploading();
            httpResponse = httpclient.execute(httpPost, httpContext);
            responseString = EntityUtils.toString(httpResponse.getEntity());

            gettingLink();
            downloadlink = parseFileUrl(responseString);
            if (downloadlink == null) {
                throw new Exception("Litterbox.Catbox.moe upload failed (" + httpResponse.getStatusLine() + "): " + responseString);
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
