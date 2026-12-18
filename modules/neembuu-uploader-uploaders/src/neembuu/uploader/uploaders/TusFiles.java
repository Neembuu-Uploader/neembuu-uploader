/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.uploaders;

import shashaank.smallmodule.SmallModule;
import neembuu.uploader.interfaces.Uploader;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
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
import org.apache.http.client.protocol.ClientContext;
import org.apache.http.entity.mime.HttpMultipartMode;
import org.apache.http.entity.mime.MultipartEntity;
import org.apache.http.entity.mime.content.StringBody;
import org.apache.http.impl.client.BasicCookieStore;
import org.apache.http.message.BasicNameValuePair;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.protocol.HttpContext;
import org.apache.http.util.EntityUtils;
import org.json.JSONArray;
import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/**
 * Send.now (formerly TusFiles.net, then Send.cm). Anonymous upload only.
 * <p>
 * The upload page (https://send.now/upload) has the form {@code #uploadfile}
 * whose action is the upload script of a file server
 * ({@code https://dNNNN.send.now/cgi-bin/upload.cgi?upload_type=file&utype=anon}).
 * The file goes there in one multipart request ({@code file_0}, with the
 * other fields of the form and {@code keepalive=1}, as the page sends it);
 * the last line of the answer is a JSON array like
 * {@code [{"file_code":"abcdefghijkl","file_status":"OK"}]}.
 * The download link is {@code https://send.now/{file_code}}.
 * <p>
 * The page with the delete link ({@code https://send.now/?op=upload_result})
 * and the login are behind a Cloudflare challenge that a plain HTTP client
 * can not pass, so there is no delete link and no account.
 *
 * @author davidepastore
 */
@SmallModule(
    exports={TusFiles.class},
    interfaces={Uploader.class},
    name="Send.now"
)
public class TusFiles extends AbstractUploader{

    static final String SITE_URL = "https://send.now";
    static final String UPLOAD_PAGE_URL = SITE_URL + "/upload";
    /** 100 GB: the file size limit the site states (not checked on the site itself). */
    static final long MAX_FILE_SIZE = 100L * 1024 * 1024 * 1024;

    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private final HttpContext httpContext = new BasicHttpContext();
    private HttpResponse httpResponse;
    private NUHttpPost httpPost;
    private CookieStore cookieStore;
    private String responseString;
    private Document doc;
    private String uploadURL;

    private String downloadlink = "";

    public TusFiles() {
        downURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        delURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        host = "Send.now";
        maxFileSizeLimit = MAX_FILE_SIZE;
    }

    @Override
    public void run() {
        try {
            cookieStore = new BasicCookieStore();
            httpContext.setAttribute(ClientContext.COOKIE_STORE, cookieStore);

            if (file.length() > maxFileSizeLimit) {
                throw new NUMaxFileSizeException(maxFileSizeLimit, file.getName(), host);
            }
            uploadInitialising();

            responseString = NUHttpClientUtils.getData(UPLOAD_PAGE_URL, httpContext);
            doc = Jsoup.parse(responseString, UPLOAD_PAGE_URL);
            Element uploadForm = findUploadForm(doc);
            if (uploadForm == null) {
                throw new Exception("Upload form not found on " + UPLOAD_PAGE_URL);
            }
            uploadURL = uploadForm.attr("abs:action");

            httpPost = new NUHttpPost(uploadURL);
            httpPost.setHeader("Referer", UPLOAD_PAGE_URL);
            httpPost.setHeader("Origin", SITE_URL);
            MultipartEntity mpEntity = new MultipartEntity(HttpMultipartMode.BROWSER_COMPATIBLE);
            for (NameValuePair field : formFields(uploadForm)) {
                mpEntity.addPart(field.getName(), new StringBody(field.getValue()));
            }
            mpEntity.addPart("keepalive", new StringBody("1"));
            mpEntity.addPart("file_0", createMonitoredFileBody());
            httpPost.setEntity(mpEntity);

            NULogger.getLogger().log(Level.INFO, "executing request {0}", httpPost.getRequestLine());
            NULogger.getLogger().info("Now uploading your file into Send.now");
            uploading();
            httpResponse = httpclient.execute(httpPost, httpContext);
            int status = httpResponse.getStatusLine().getStatusCode();
            responseString = EntityUtils.toString(httpResponse.getEntity());
            if (status != 200) {
                throw new Exception("Send.now upload failed: HTTP " + status);
            }

            //Read the links
            gettingLink();
            downloadlink = downloadLink(parseFileCode(responseString));

            NULogger.getLogger().log(Level.INFO, "Download link : {0}", downloadlink);
            downURL = downloadlink;
            delURL = UploadStatus.NA.getLocaleSpecificString();

            uploadFinished();
        } catch(NUException ex){
            ex.printError();
            uploadInvalid();
        } catch (Exception e) {
            Logger.getLogger(getClass().getName()).log(Level.SEVERE, null, e);

            uploadFailed();
        }
    }

    /**
     * Find the upload form of the upload page: the form that posts to the
     * upload script of a file server.
     * @param doc the upload page
     * @return the upload form, or null if the page has none (a challenge page...)
     */
    static Element findUploadForm(Document doc) {
        Element form = doc.select("form#uploadfile[action*=/cgi-bin/upload.cgi]").first();
        if (form == null) {
            form = doc.select("form[action*=/cgi-bin/upload.cgi]").first();
        }
        return form;
    }

    /**
     * The fields of the upload form the page sends with the file: every named
     * input, select and textarea but the file inputs; an unchecked checkbox
     * is sent empty.
     * @param form the upload form
     * @return the fields, in the order of the form
     */
    static List<NameValuePair> formFields(Element form) {
        List<NameValuePair> fields = new ArrayList<NameValuePair>();
        for (Element element : form.select("input[name], select[name], textarea[name]")) {
            String name = element.attr("name");
            String value;
            if (element.tagName().equals("select")) {
                Element option = element.select("option[selected]").first();
                if (option == null) {
                    option = element.select("option").first();
                }
                value = option == null ? "" : (option.hasAttr("value") ? option.attr("value") : option.text());
            } else if (element.tagName().equals("textarea")) {
                value = element.val();
            } else {
                String type = element.attr("type").toLowerCase();
                if (type.equals("file") || type.equals("submit") || type.equals("button")) {
                    continue;
                }
                if (type.equals("checkbox") || type.equals("radio")) {
                    value = element.hasAttr("checked") ? (element.hasAttr("value") ? element.attr("value") : "on") : "";
                    if (type.equals("radio") && value.isEmpty()) {
                        continue;
                    }
                } else {
                    value = element.attr("value");
                }
            }
            fields.add(new BasicNameValuePair(name, value));
        }
        return fields;
    }

    /**
     * Read the file code from the answer of the upload script: its last line
     * is a JSON array with one object per file.
     * @param response the answer of the upload script
     * @return the file code
     * @throws Exception if the answer has no file code or the file was refused
     */
    static String parseFileCode(String response) throws Exception {
        String text = response == null ? "" : response.trim();
        String lastLine = text.substring(text.lastIndexOf('\n') + 1).trim();
        JSONArray files;
        try {
            files = new JSONArray(lastLine);
        } catch (Exception ex) {
            throw new Exception("Unexpected answer from Send.now: "
                    + (text.length() > 200 ? text.substring(0, 200) : text));
        }
        if (files.length() == 0) {
            throw new Exception("Send.now uploaded no file");
        }
        JSONObject result = files.getJSONObject(0);
        String fileStatus = result.optString("file_status");
        String fileCode = result.optString("file_code");
        if (!"OK".equals(fileStatus) || fileCode.isEmpty()) {
            throw new Exception("Send.now refused the file: " + fileStatus);
        }
        return fileCode;
    }

    static String downloadLink(String fileCode) {
        return SITE_URL + "/" + fileCode;
    }

}
