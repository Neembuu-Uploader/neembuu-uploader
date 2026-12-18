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
import neembuu.uploader.accounts.NitroFlareAccount;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.uploaders.NUMaxFileSizeException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpPost;
import neembuu.uploader.interfaces.UploadStatus;
import neembuu.uploader.interfaces.abstractimpl.AbstractUploader;
import neembuu.uploader.uploaders.common.StringUtils;
import neembuu.uploader.utils.NUHttpClientUtils;
import neembuu.uploader.utils.NULogger;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.entity.mime.HttpMultipartMode;
import org.apache.http.entity.mime.MultipartEntity;
import org.apache.http.entity.mime.content.StringBody;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.protocol.HttpContext;
import org.apache.http.util.EntityUtils;
import neembuu.uploader.interfaces.UploaderAccountNecessary;

/**
 *
 * @author Paralytic
 */
@SmallModule(
    exports={NitroFlare.class,NitroFlareAccount.class},
    interfaces={Uploader.class,Account.class},
    name="NitroFlare.com"
)
public class NitroFlare extends AbstractUploader implements UploaderAccountNecessary{
    
    NitroFlareAccount nitroFlareAccount = (NitroFlareAccount) getAccountsProvider().getAccount("NitroFlare.com");
    
    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private HttpContext httpContext = new BasicHttpContext();
    private HttpResponse httpResponse;
    private NUHttpPost httpPost;
    private String responseString;
    private String uploadURL;
    private String nf_user = "";
    
    private String downloadlink = "";
    private String deletelink = "";

    public NitroFlare() {
        downURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        delURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        host = "NitroFlare.com";
        if (nitroFlareAccount.loginsuccessful) {
            host = nitroFlareAccount.username + " | NitroFlare.com";
        }
        maxFileSizeLimit = 10737418240L; // 10 GB (default)
        
    }

    private void initialize() throws Exception {
        responseString = NUHttpClientUtils.getData("https://www.nitroflare.com", httpContext);
        uploadURL = findFileUploadPageUrl(responseString);
        
        responseString = NUHttpClientUtils.getData(uploadURL, httpContext);
        nf_user = parseUploadUser(responseString);
        
        uploadURL = parseUploadServerUrl(responseString);
    }

    /**
     * Build the URL of the upload page from the link on the homepage.
     * @param homepage the homepage of a logged-in user.
     * @return the URL of plugins/fileupload/index.php with its query string.
     */
    static String findFileUploadPageUrl(String homepage) {
        return "http://www.nitroflare.com/plugins/fileupload/index.php" + StringUtils.stringBetweenTwoStrings(homepage, "plugins/fileupload/index.php", "\"");
    }

    /**
     * Read the user hash from the upload page script.
     * @param uploadPage the plugins/fileupload/index.php page.
     * @return the value of the <code>user</code> parameter.
     */
    static String parseUploadUser(String uploadPage) {
        String script = StringUtils.stringUntilString(uploadPage, "var links = '");
        return StringUtils.stringBetweenTwoStrings(script, "user: '", "'");
    }

    /**
     * Read the upload server URL from the upload page script.
     * @param uploadPage the plugins/fileupload/index.php page.
     * @return the URL to post the file to.
     */
    static String parseUploadServerUrl(String uploadPage) {
        String script = StringUtils.stringUntilString(uploadPage, "var links = '");
        return StringUtils.stringBetweenTwoStrings(script, "url: \"", "\"");
    }

    /**
     * Read the download link from the upload server's JSON answer.
     * @param response the upload response.
     * @return the download link.
     */
    static String parseDownloadLink(String response) {
        return StringUtils.stringBetweenTwoStrings(response.replaceAll("\\\\", ""), "\"url\":\"", "\"");
    }

    @Override
    public void run() {
        try {
            if (nitroFlareAccount.loginsuccessful) {
                httpContext = nitroFlareAccount.getHttpContext();
                maxFileSizeLimit = 10737418240L; // 10 GB
            } else {
                host = "NitroFlare.com";
                uploadInvalid();
                return;
            }

            if (file.length() > maxFileSizeLimit) {
                throw new NUMaxFileSizeException(maxFileSizeLimit, file.getName(), host);
            }
            uploadInitialising();
            initialize();

            httpPost = new NUHttpPost(uploadURL);
            MultipartEntity mpEntity = new MultipartEntity(HttpMultipartMode.BROWSER_COMPATIBLE);
            mpEntity.addPart("user", new StringBody(nf_user));
            mpEntity.addPart("files[]", createMonitoredFileBody());
            httpPost.setEntity(mpEntity);
            
            NULogger.getLogger().log(Level.INFO, "executing request {0}", httpPost.getRequestLine());
            NULogger.getLogger().info("Now uploading your file into NitroFlare.com");
            uploading();
            httpResponse = httpclient.execute(httpPost, httpContext);
            responseString = EntityUtils.toString(httpResponse.getEntity());
            
            //Read the links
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
