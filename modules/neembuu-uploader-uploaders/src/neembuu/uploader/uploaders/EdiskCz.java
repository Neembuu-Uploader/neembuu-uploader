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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import neembuu.uploader.accounts.EdiskCzAccount;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.uploaders.NUMaxFileSizeException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpPost;
import neembuu.uploader.interfaces.UploadStatus;
import neembuu.uploader.interfaces.abstractimpl.AbstractUploader;
import neembuu.uploader.utils.NUHttpClientUtils;
import neembuu.uploader.utils.NULogger;
import org.apache.http.HttpResponse;
import org.apache.http.client.CookieStore;
import org.apache.http.client.HttpClient;
import org.apache.http.client.protocol.ClientContext;
import org.apache.http.entity.mime.HttpMultipartMode;
import org.apache.http.entity.mime.MultipartEntity;
import org.apache.http.impl.client.BasicCookieStore;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.protocol.HttpContext;
import org.apache.http.util.EntityUtils;
import org.json.JSONArray;
import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/**
 * Uploads to eDisk.cz with its jQuery-File-Upload widget: the file is posted
 * as "files[]" to the upload server named in the widget's data-url (e.g.
 * https://data12.edisk.cz/uploader/multiupload/&lt;hash&gt;?locale=cs), which
 * answers with JSON carrying a "redirect_after" verify URL. Opening that URL
 * leads to the page listing the download and delete links.
 *
 * @author Paralytic
 */
@SmallModule(
    exports={EdiskCz.class,EdiskCzAccount.class},
    interfaces={Uploader.class,Account.class},
    name="EDisk.cz"
)
public class EdiskCz extends AbstractUploader{

    static final String HOMEPAGE = "https://www.edisk.cz/";
    static final String UPLOAD_PAGE = "https://www.edisk.cz/nahrani-souboru/";
    static final String GROUP_PAGE = "https://www.edisk.cz/files/group/";

    EdiskCzAccount ediskCzAccount = (EdiskCzAccount) getAccountsProvider().getAccount("EDisk.cz");

    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private HttpContext httpContext = new BasicHttpContext();
    private HttpResponse httpResponse;
    private NUHttpPost httpPost;
    private CookieStore cookieStore;
    private String responseString;
    private String uploadURL;

    private String downloadlink = "";
    private String deletelink = "";

    public EdiskCz() {
        downURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        delURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        host = "EDisk.cz";
        if (ediskCzAccount.loginsuccessful) {
            host = ediskCzAccount.username + " | EDisk.cz";
        }
        maxFileSizeLimit = 10737418240L; // 10 GB per file

    }

    private void initialize() throws Exception {
        responseString = NUHttpClientUtils.getData(HOMEPAGE, httpContext);
        uploadURL = findUploadUrl(Jsoup.parse(responseString));
        if (uploadURL.isEmpty()) {
            responseString = NUHttpClientUtils.getData(UPLOAD_PAGE, httpContext);
            uploadURL = findUploadUrl(Jsoup.parse(responseString));
        }
        if (uploadURL.isEmpty()) {
            throw new Exception("Upload widget not found on the EDisk.cz homepage");
        }
    }

    /**
     * Find the upload URL: the data-url of the file input of the upload
     * widget, e.g. https://data12.edisk.cz/uploader/multiupload/&lt;hash&gt;?locale=cs.
     * @param doc the homepage or the upload page
     * @return the upload URL, or an empty string if the page has no widget
     */
    static String findUploadUrl(Document doc) {
        Element input = doc.select("input.fileupload[data-url]").first();
        if (input == null) {
            return "";
        }
        return input.attr("data-url").trim();
    }

    /**
     * Read the error the upload server reports for the file, if any. The
     * response follows jQuery-File-Upload: {"files":[{"name":...,"error":...}],
     * "redirect_after":...}.
     * @param response the upload response
     * @return the error message, or null if no file has an error
     */
    static String findUploadError(String response) {
        JSONObject json;
        try {
            json = new JSONObject(response);
        } catch (Exception e) {
            return "Not a JSON response: " + response;
        }
        if (json.has("error")) {
            return json.optString("error");
        }
        JSONArray files = json.optJSONArray("files");
        if (files != null) {
            for (int i = 0; i < files.length(); i++) {
                JSONObject file = files.optJSONObject(i);
                if (file != null && file.has("error") && !file.optString("error").isEmpty()) {
                    return file.optString("error");
                }
            }
        }
        return null;
    }

    /**
     * Read the verify URL to open after the upload, e.g.
     * https://data12.edisk.cz/uploader/verify/&lt;hash&gt;/.
     * @param response the upload response
     * @return the verify URL, or an empty string if the response has none
     */
    static String findVerifyUrl(String response) {
        try {
            return new JSONObject(response).optString("redirect_after", "").trim();
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * Build the URL of the page that lists the files of an upload from the
     * verify URL: the browser ends up there after the verify step.
     * @param verifyUrl e.g. https://data12.edisk.cz/uploader/verify/&lt;hash&gt;/
     * @return e.g. https://www.edisk.cz/files/group/&lt;hash&gt;/, or null if the
     * verify URL carries no hash
     */
    static String buildGroupUrl(String verifyUrl) {
        Matcher matcher = Pattern.compile("/verify/([0-9a-fA-F]+)").matcher(verifyUrl);
        if (!matcher.find()) {
            return null;
        }
        return GROUP_PAGE + matcher.group(1) + "/";
    }

    /**
     * Read the download link from the files page: the value of the input
     * holding a /stahni/ link.
     * @param doc the files page
     * @return the download link, or null if there is none
     */
    static String findDownloadLink(Document doc) {
        Element input = doc.select("input[value*=edisk.cz/stahni/]").first();
        return input == null ? null : input.attr("value");
    }

    /**
     * Read the delete link from the files page: the value of the input
     * holding a /smazat/ link.
     * @param doc the files page
     * @return the delete link, or null if there is none
     */
    static String findDeleteLink(Document doc) {
        Element input = doc.select("input[value*=edisk.cz/smazat/]").first();
        return input == null ? null : input.attr("value");
    }

    @Override
    public void run() {
        try {
            if (ediskCzAccount.loginsuccessful) {
                httpContext = ediskCzAccount.getHttpContext();
            } else {
                cookieStore = new BasicCookieStore();
                httpContext.setAttribute(ClientContext.COOKIE_STORE, cookieStore);
            }

            if (file.length() > maxFileSizeLimit) {
                throw new NUMaxFileSizeException(maxFileSizeLimit, file.getName(), host);
            }
            uploadInitialising();
            initialize();

            httpPost = new NUHttpPost(uploadURL);
            httpPost.setHeader("Accept", "application/json, text/javascript, */*; q=0.01");
            httpPost.setHeader("Referer", HOMEPAGE);
            MultipartEntity mpEntity = new MultipartEntity(HttpMultipartMode.BROWSER_COMPATIBLE);
            mpEntity.addPart("files[]", createMonitoredFileBody());
            httpPost.setEntity(mpEntity);

            NULogger.getLogger().log(Level.INFO, "executing request {0}", httpPost.getRequestLine());
            NULogger.getLogger().info("Now uploading your file into EDisk.cz");
            uploading();
            httpResponse = httpclient.execute(httpPost, httpContext);
            responseString = EntityUtils.toString(httpResponse.getEntity());

            gettingLink();
            String error = findUploadError(responseString);
            if (error != null) {
                throw new Exception("EDisk.cz upload error: " + error);
            }
            String verifyUrl = findVerifyUrl(responseString);
            if (verifyUrl.isEmpty()) {
                throw new Exception("No verify URL in the EDisk.cz upload response: " + responseString);
            }

            // The verify step redirects to the page listing the uploaded files
            responseString = NUHttpClientUtils.getData(verifyUrl, httpContext);
            Document doc = Jsoup.parse(responseString);
            downloadlink = findDownloadLink(doc);
            if (downloadlink == null) {
                String groupUrl = buildGroupUrl(verifyUrl);
                if (groupUrl != null) {
                    doc = Jsoup.parse(NUHttpClientUtils.getData(groupUrl, httpContext));
                    downloadlink = findDownloadLink(doc);
                }
            }
            if (downloadlink == null) {
                throw new Exception("No download link on the EDisk.cz files page");
            }
            deletelink = findDeleteLink(doc);
            if (deletelink == null) {
                deletelink = UploadStatus.NA.getLocaleSpecificString();
            }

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
