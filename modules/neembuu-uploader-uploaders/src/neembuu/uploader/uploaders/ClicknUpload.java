/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.uploaders;

import shashaank.smallmodule.SmallModule;
import neembuu.uploader.interfaces.Uploader;
import neembuu.uploader.interfaces.Account;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import neembuu.uploader.accounts.ClicknUploadAccount;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.uploaders.NUMaxFileSizeException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpPost;
import neembuu.uploader.interfaces.UploadStatus;
import neembuu.uploader.interfaces.abstractimpl.AbstractUploader;
import neembuu.uploader.utils.NUHttpClientUtils;
import neembuu.uploader.utils.NULogger;
import org.apache.http.HttpResponse;
import org.apache.http.NameValuePair;
import org.apache.http.client.CookieStore;
import org.apache.http.client.HttpClient;
import org.apache.http.client.entity.UrlEncodedFormEntity;
import org.apache.http.client.protocol.ClientContext;
import org.apache.http.entity.mime.HttpMultipartMode;
import org.apache.http.entity.mime.MultipartEntity;
import org.apache.http.entity.mime.content.StringBody;
import org.apache.http.impl.client.BasicCookieStore;
import org.apache.http.message.BasicNameValuePair;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.protocol.HttpContext;
import org.apache.http.util.EntityUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import java.util.Random;

/**
 *
 * @author Paralytic
 */
@SmallModule(
    exports={ClicknUpload.class,ClicknUploadAccount.class},
    interfaces={Uploader.class,Account.class},
    name="ClicknUpload.com"
)
public class ClicknUpload extends AbstractUploader{
    
    ClicknUploadAccount clicknUploadAccount = (ClicknUploadAccount) getAccountsProvider().getAccount("ClicknUpload.com");
    
    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private HttpContext httpContext = new BasicHttpContext();
    private HttpResponse httpResponse;
    private NUHttpPost httpPost;
    private CookieStore cookieStore;
    private String responseString;
    private Document doc;
    private String uploadURL;
    private String userType;
    private String sessionID = "";
    private String srv_tmp_url = "";
    private String uploadid_s = "";
    private String upload_fn = "";
    
    private String downloadlink = "";
    private String deletelink = "";

    public ClicknUpload() {
        downURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        delURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        host = "ClicknUpload.com";
        if (clicknUploadAccount.loginsuccessful) {
            host = clicknUploadAccount.username + " | ClicknUpload.com";
        }
        maxFileSizeLimit = 2147483648L; // 2 GB (default)
        
    }

    private void initialize() throws Exception {
        responseString = NUHttpClientUtils.getData("https://clicknupload.click/", httpContext);
        doc = Jsoup.parse(responseString);
        Element uploadForm = findUploadForm(doc);
        if (uploadForm == null) {
            throw new Exception("Upload form not found on the ClicknUpload homepage");
        }
        uploadURL = uploadForm.attr("action");
        srv_tmp_url = uploadForm.select("input[name=srv_tmp_url]").attr("value");
        sessionID = uploadForm.select("input[name=sess_id]").attr("value");
    }
    
    /**
     * Find the upload form (name "file") on the ClicknUpload homepage.
     * @param doc the homepage
     * @return the upload form, or null if the page has none
     */
    static Element findUploadForm(Document doc) {
        return doc.select("form[name=file]").first();
    }
    
    /**
     * Build the URL to post the file to.
     * @param formAction the action of the upload form, ending with "upload_id="
     * @param uploadId a random upload id
     * @param userType "reg" or "anon"
     * @return the upload URL
     */
    static String buildUploadUrl(String formAction, String uploadId, String userType) {
        return formAction + uploadId + "&js_on=1&utype=" + userType + "&upload_type=file";
    }
    
    /**
     * Read the uploaded file's code from the page the upload server returns.
     * @param doc the upload response
     * @return the value of the "fn" textarea, or an empty string if there is none
     */
    static String findUploadedFileCode(Document doc) {
        return doc.select("textarea[name=fn]").val();
    }
    
    /**
     * Read the download link from the upload result page: the first textarea.
     * @param doc the upload result page
     * @return the download link, or null if the page has no textarea
     */
    static String findDownloadLink(Document doc) {
        Element textarea = doc.select("textarea").first();
        if (textarea == null) {
            return null;
        }
        return textarea.val();
    }
    
    /**
     * Read the delete link from the upload result page: the fourth textarea.
     * @param doc the upload result page
     * @return the delete link, or an empty string if there is none
     */
    static String findDeleteLink(Document doc) {
        return doc.select("textarea").eq(3).val();
    }

    @Override
    public void run() {
        try {
            if (clicknUploadAccount.loginsuccessful) {
                userType = "reg";
                httpContext = clicknUploadAccount.getHttpContext();
                maxFileSizeLimit = 2147483648L; // 2 GB
            } else {
                userType = "anon";
                cookieStore = new BasicCookieStore();
                httpContext.setAttribute(ClientContext.COOKIE_STORE, cookieStore);
                maxFileSizeLimit = 2147483648L; // 2 GB
            }

            if (file.length() > maxFileSizeLimit) {
                throw new NUMaxFileSizeException(maxFileSizeLimit, file.getName(), host);
            }
            uploadInitialising();
            initialize();

            long uploadID;
            Random random = new Random();
            uploadID = Math.round(random.nextFloat() * Math.pow(10,12));
            uploadid_s = String.valueOf(uploadID);
            
            uploadURL = buildUploadUrl(uploadURL, uploadid_s, userType);
            httpPost = new NUHttpPost(uploadURL);
            MultipartEntity mpEntity = new MultipartEntity(HttpMultipartMode.BROWSER_COMPATIBLE);
            mpEntity.addPart("upload_type", new StringBody("file"));
            mpEntity.addPart("utype", new StringBody(userType));
            mpEntity.addPart("sess_id", new StringBody(sessionID));
            mpEntity.addPart("srv_tmp_url", new StringBody(srv_tmp_url));
            mpEntity.addPart("file_0", createMonitoredFileBody());
            mpEntity.addPart("link_rcpt", new StringBody(""));
            mpEntity.addPart("link_pass", new StringBody(""));
            mpEntity.addPart("to_folder", new StringBody(""));
            mpEntity.addPart("submit_btn", new StringBody("Start Upload"));
            httpPost.setEntity(mpEntity);
            
            NULogger.getLogger().log(Level.INFO, "executing request {0}", httpPost.getRequestLine());
            NULogger.getLogger().info("Now uploading your file into ClicknUpload.com");
            uploading();
            httpResponse = httpclient.execute(httpPost, httpContext);
            responseString = EntityUtils.toString(httpResponse.getEntity());
            
            doc = Jsoup.parse(responseString);
            
            //Read the links
            gettingLink();
            upload_fn = findUploadedFileCode(doc);
            if (upload_fn != null) {
                httpPost = new NUHttpPost("https://clicknupload.click/");
                List<NameValuePair> formparams = new ArrayList<NameValuePair>();
                formparams.add(new BasicNameValuePair("fn", upload_fn));
                formparams.add(new BasicNameValuePair("op", "upload_result"));
                formparams.add(new BasicNameValuePair("st", "OK"));

                UrlEncodedFormEntity entity = new UrlEncodedFormEntity(formparams, "UTF-8");
                httpPost.setEntity(entity);
                httpResponse = httpclient.execute(httpPost, httpContext);
                responseString = EntityUtils.toString(httpResponse.getEntity());
                
                doc = Jsoup.parse(responseString);
                downloadlink = findDownloadLink(doc);
                if (downloadlink == null) {
                    throw new Exception("Upload result not found on ClicknUpload");
                }
                deletelink = findDeleteLink(doc);

                NULogger.getLogger().log(Level.INFO, "Delete link : {0}", deletelink);
                NULogger.getLogger().log(Level.INFO, "Download link : {0}", downloadlink);
                downURL = downloadlink;
                delURL = deletelink;
                
                uploadFinished();
            }
        } catch(NUException ex){
            ex.printError();
            uploadInvalid();
        } catch (Exception e) {
            Logger.getLogger(getClass().getName()).log(Level.SEVERE, null, e);

            uploadFailed();
        }
    }
    
}
