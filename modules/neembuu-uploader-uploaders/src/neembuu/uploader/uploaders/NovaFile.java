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
import neembuu.uploader.accounts.NovaFileAccount;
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
import org.apache.http.client.HttpClient;
import org.apache.http.client.entity.UrlEncodedFormEntity;
import org.apache.http.entity.mime.HttpMultipartMode;
import org.apache.http.entity.mime.MultipartEntity;
import org.apache.http.entity.mime.content.StringBody;
import org.apache.http.message.BasicNameValuePair;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.protocol.HttpContext;
import org.apache.http.util.EntityUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import java.util.Random;
import neembuu.uploader.interfaces.UploaderAccountNecessary;

/**
 *
 * @author Paralytic
 */
@SmallModule(
    exports={NovaFile.class,NovaFileAccount.class},
    interfaces={Uploader.class,Account.class},
    name="NovaFile.com"
)
public class NovaFile extends AbstractUploader implements UploaderAccountNecessary{
    
    NovaFileAccount novaFileAccount = (NovaFileAccount) getAccountsProvider().getAccount("NovaFile.com");
    
    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private HttpContext httpContext = new BasicHttpContext();
    private HttpResponse httpResponse;
    private NUHttpPost httpPost;
    private String responseString;
    private Document doc;
    private Element uploadForm;
    private String uploadURL;
    private String sess_id = "";
    private String uploadid_s = "";
    private String upload_fn = "";
    private String srv_tmp_url = "";
    private String srv_id = "";
    
    private String downloadlink = "";
    private String deletelink = "";

    public NovaFile() {
        downURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        delURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        host = "NovaFile.com";
        if (novaFileAccount.loginsuccessful) {
            host = novaFileAccount.username + " | NovaFile.com";
        }
        maxFileSizeLimit = 2097152000L; // 2,000 MB (default)
        
    }

    private void initialize() throws Exception {
        responseString = NUHttpClientUtils.getData("https://novafile.org/?op=upload", httpContext);
        
        doc = Jsoup.parse(responseString);
        
        uploadForm = findUploadForm(doc);
        if (uploadForm == null) {
            throw new Exception("Upload form not found on the NovaFile upload page");
        }
        uploadURL = uploadForm.attr("action");
        srv_tmp_url = uploadForm.select("input[name=srv_tmp_url]").attr("value");
        sess_id = uploadForm.select("input[name=sess_id]").attr("value");
        srv_id = uploadForm.select("input[name=srv_id]").attr("value");
    }
    
    /**
     * Find the upload form on the NovaFile upload page (only shown to
     * logged-in users): the form that carries the srv_tmp_url field.
     * @param doc the upload page
     * @return the upload form, or null if the page has none
     */
    static Element findUploadForm(Document doc) {
        return doc.select("form:has(input[name=srv_tmp_url])").first();
    }
    
    /**
     * Build the URL to post the file to.
     * @param formAction the action of the upload form, e.g. http://s07.novafile.com/upload/26
     * @param uploadId a random upload id
     * @return e.g. http://s07.novafile.com/upload/26/?X-Progress-ID=6320548861194
     */
    static String buildUploadUrl(String formAction, String uploadId) {
        return formAction + "/?X-Progress-ID=" + uploadId;
    }
    
    /**
     * Read the uploaded file's code from the page the upload server returns.
     * @param doc the upload response
     * @return the value of the "fn" input, or an empty string if there is none
     */
    static String findUploadedFileCode(Document doc) {
        return doc.select("input[name=fn]").val();
    }
    
    /**
     * Read the download link from the upload result page: the link in the
     * second cell of the third row of the first table.
     * @param doc the upload result page
     * @return the download link, or null if the page has no table
     */
    static String findDownloadLink(Document doc) {
        Element table = doc.select("table").first();
        if (table == null) {
            return null;
        }
        return table.select("tr:nth-child(3)").select("td:nth-child(2)").select("a").attr("href");
    }
    
    /**
     * Read the delete link from the upload result page: the value of the
     * input in the second cell of the seventh row of the first table.
     * @param doc the upload result page
     * @return the delete link, or null if the page has no table
     */
    static String findDeleteLink(Document doc) {
        Element table = doc.select("table").first();
        if (table == null) {
            return null;
        }
        return table.select("tr:nth-child(7)").select("td:nth-child(2)").select("input").attr("value");
    }

    @Override
    public void run() {
        try {
            if (novaFileAccount.loginsuccessful) {
                httpContext = novaFileAccount.getHttpContext();
                maxFileSizeLimit = 2097152000L; // 2,000 MB
            } else {
                host = "NovaFile.com";
                uploadInvalid();
                return;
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

            uploadURL = buildUploadUrl(uploadURL, uploadid_s);
            // http://s07.novafile.com/upload/26/?X-Progress-ID=6320548861194
            httpPost = new NUHttpPost(uploadURL);
            MultipartEntity mpEntity = new MultipartEntity(HttpMultipartMode.BROWSER_COMPATIBLE);
            mpEntity.addPart("upload_type", new StringBody("file"));
            mpEntity.addPart("srv_id", new StringBody(srv_id));
            mpEntity.addPart("sess_id", new StringBody(sess_id));
            mpEntity.addPart("srv_tmp_url", new StringBody(srv_tmp_url));
            mpEntity.addPart("file_1", createMonitoredFileBody());
            mpEntity.addPart("tos", new StringBody("1"));
            httpPost.setEntity(mpEntity);
            
            NULogger.getLogger().log(Level.INFO, "executing request {0}", httpPost.getRequestLine());
            NULogger.getLogger().info("Now uploading your file into NovaFile.com");
            uploading();
            httpResponse = httpclient.execute(httpPost, httpContext);
            responseString = EntityUtils.toString(httpResponse.getEntity());
            
            doc = Jsoup.parse(responseString);
            
            //Read the links
            gettingLink();
            upload_fn = findUploadedFileCode(doc);
            if (upload_fn != null) {
                httpPost = new NUHttpPost("https://novafile.org/");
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
                deletelink = findDeleteLink(doc);
                if (downloadlink == null) {
                    throw new Exception("Upload result table not found on NovaFile");
                }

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
