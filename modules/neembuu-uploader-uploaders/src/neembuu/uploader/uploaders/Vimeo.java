/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.uploaders;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;
import neembuu.uploader.accounts.VimeoAccount;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.uploaders.NUFileExtensionException;
import neembuu.uploader.exceptions.uploaders.NUMaxFileSizeException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpPost;
import neembuu.uploader.interfaces.Account;
import neembuu.uploader.interfaces.UploadStatus;
import neembuu.uploader.interfaces.Uploader;
import neembuu.uploader.interfaces.UploaderAccountNecessary;
import neembuu.uploader.interfaces.abstractimpl.AbstractUploader;
import neembuu.uploader.uploaders.common.FileUtils;
import neembuu.uploader.uploaders.common.MonitoredFileEntity;
import neembuu.uploader.uploaders.common.MonitoredInputStream;
import neembuu.uploader.utils.NULogger;
import org.apache.http.Header;
import org.apache.http.HttpEntity;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.client.methods.HttpEntityEnclosingRequestBase;
import org.apache.http.client.methods.HttpHead;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.InputStreamEntity;
import org.apache.http.entity.StringEntity;
import org.apache.http.util.EntityUtils;
import org.json.JSONException;
import org.json.JSONObject;
import shashaank.smallmodule.SmallModule;

/**
 * Uploads videos to Vimeo with the resumable (tus) approach of the Vimeo API
 * (https://developer.vimeo.com/api/upload/videos):
 * <ol>
 * <li>POST https://api.vimeo.com/me/videos with
 * {"upload":{"approach":"tus","size":...}} creates the video and returns
 * upload.upload_link and the video link;</li>
 * <li>PATCH upload.upload_link with the file (Tus-Resumable: 1.0.0,
 * Upload-Offset: 0, Content-Type: application/offset+octet-stream);</li>
 * <li>HEAD upload.upload_link returns Upload-Offset: when it is smaller than
 * the file size, the rest of the file is PATCHed from that offset.</li>
 * </ol>
 */
@SmallModule(
    exports={Vimeo.class,VimeoAccount.class},
    interfaces={Uploader.class,Account.class},
    name="Vimeo.com"
)
public class Vimeo extends AbstractUploader implements UploaderAccountNecessary {

    VimeoAccount vimeoAccount = (VimeoAccount) getAccountsProvider().getAccount("Vimeo.com");

    static final String CREATE_VIDEO_URL = VimeoAccount.API_URL + "/me/videos?fields=uri,link,upload";
    static final String TUS_VERSION = "1.0.0";
    static final String TUS_CONTENT_TYPE = "application/offset+octet-stream";
    /** "The maximum file size is 300 GB" (upload guide, "Before you begin"). */
    static final long MAX_FILE_SIZE = 300L * 1024 * 1024 * 1024;
    private static final int MAX_RESUMES = 5;

    /** Common video containers; Vimeo does not accept audio, image or other files. */
    static final String[] VIDEO_EXTENSIONS = {"3g2", "3gp", "avi", "dv", "f4v", "flv", "m2ts", "m2v", "m4v",
        "mkv", "mov", "mp4", "mpeg", "mpg", "mts", "mxf", "ogv", "qt", "ts", "vob", "webm", "wmv"};

    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private HttpResponse httpResponse;
    private String responseString;

    public Vimeo() {
        host = "Vimeo.com";
        downURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        delURL = UploadStatus.NA.getLocaleSpecificString();
        maxFileSizeLimit = MAX_FILE_SIZE;
        if (vimeoAccount.loginsuccessful) {
            host = vimeoAccount.username + " | Vimeo.com";
        }
    }

    /**
     * HTTP PATCH, missing from HttpClient 4.2.
     */
    static class HttpPatch extends HttpEntityEnclosingRequestBase {

        HttpPatch(String uri) {
            setURI(URI.create(uri));
        }

        @Override
        public String getMethod() {
            return "PATCH";
        }
    }

    /**
     * @param fileName the file name
     * @return true if the file has a video extension
     */
    static boolean isVideoFile(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot < 0) {
            return false;
        }
        String ext = fileName.substring(dot + 1).toLowerCase(Locale.US);
        for (String e : VIDEO_EXTENSIONS) {
            if (e.equals(ext)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Build the body of POST /me/videos for a resumable upload.
     * @param name the title of the video
     * @param size the size of the file in bytes
     * @return the JSON body
     */
    static String buildCreateVideoBody(String name, long size) {
        try {
            JSONObject upload = new JSONObject();
            upload.put("approach", "tus");
            upload.put("size", size);
            JSONObject body = new JSONObject();
            body.put("upload", upload);
            body.put("name", name);
            return body.toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Read upload.upload_link from the answer of POST /me/videos.
     * @param response the body of the response
     * @return the upload link, or null if it is missing or the approach is
     * not tus
     */
    static String parseUploadLink(String response) {
        try {
            JSONObject upload = new JSONObject(response).optJSONObject("upload");
            if (upload == null || !"tus".equals(upload.optString("approach"))) {
                return null;
            }
            String link = upload.optString("upload_link", "");
            return link.isEmpty() ? null : link;
        } catch (JSONException e) {
            return null;
        }
    }

    /**
     * Read the page of the video from the answer of POST /me/videos: "link",
     * or https://vimeo.com/{id} built from "uri" (/videos/{id}).
     * @param response the body of the response
     * @return the video page, or null if the response has neither field
     */
    static String parseVideoLink(String response) {
        try {
            JSONObject json = new JSONObject(response);
            String link = json.optString("link", "");
            if (!link.isEmpty() && !"null".equals(link)) {
                return link;
            }
            String uri = json.optString("uri", "");
            if (uri.startsWith("/videos/")) {
                return "https://vimeo.com/" + uri.substring("/videos/".length());
            }
            return null;
        } catch (JSONException e) {
            return null;
        }
    }

    /**
     * Read a tus Upload-Offset (or Upload-Length) header value.
     * @param header the header, may be null
     * @return the value, or -1 if the header is missing or not a number
     */
    static long parseOffset(Header header) {
        if (header == null) {
            return -1;
        }
        try {
            return Long.parseLong(header.getValue().trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private String createVideo() throws Exception {
        NUHttpPost httpPost = new NUHttpPost(CREATE_VIDEO_URL);
        httpPost.setHeader("Authorization", VimeoAccount.authorizationHeader(vimeoAccount.getToken()));
        httpPost.setHeader("Accept", VimeoAccount.ACCEPT);
        httpPost.setEntity(new StringEntity(buildCreateVideoBody(file.getName(), file.length()), ContentType.APPLICATION_JSON));
        httpResponse = httpclient.execute(httpPost);
        responseString = EntityUtils.toString(httpResponse.getEntity());
        NULogger.getLogger().info(httpResponse.getStatusLine().toString());
        int status = httpResponse.getStatusLine().getStatusCode();
        if (status != 200 && status != 201) {
            String error = VimeoAccount.parseError(responseString);
            throw new Exception("Vimeo could not create the video (" + httpResponse.getStatusLine() + "): "
                    + (error == null ? responseString : error));
        }
        return responseString;
    }

    /**
     * PATCH the file from the given offset to the upload link.
     * @return the Upload-Offset of the response, or -1 if unknown
     */
    private long patch(String uploadLink, long offset) throws Exception {
        HttpPatch patch = new HttpPatch(uploadLink);
        patch.setHeader("Tus-Resumable", TUS_VERSION);
        patch.setHeader("Upload-Offset", String.valueOf(offset));
        HttpEntity entity;
        if (offset == 0) {
            MonitoredFileEntity fileEntity = createMonitoredFileEntity();
            fileEntity.setContentType(TUS_CONTENT_TYPE);
            entity = fileEntity;
        } else {
            InputStream in = new FileInputStream(file);
            long skipped = 0;
            while (skipped < offset) {
                long n = in.skip(offset - skipped);
                if (n <= 0) {
                    in.close();
                    throw new IOException("Cannot skip to offset " + offset);
                }
                skipped += n;
            }
            long remaining = file.length() - offset;
            InputStreamEntity streamEntity = new InputStreamEntity(
                    new MonitoredInputStream(in, remaining, uploadProgress, speed), remaining);
            streamEntity.setContentType(TUS_CONTENT_TYPE);
            entity = streamEntity;
        }
        patch.setEntity(entity);
        NULogger.getLogger().log(Level.INFO, "Vimeo PATCH from offset {0}", offset);
        httpResponse = httpclient.execute(patch);
        EntityUtils.consume(httpResponse.getEntity());
        int status = httpResponse.getStatusLine().getStatusCode();
        NULogger.getLogger().info(httpResponse.getStatusLine().toString());
        if (status != 204 && status != 200 && status != 409) {
            throw new Exception("Vimeo upload failed: " + httpResponse.getStatusLine());
        }
        return parseOffset(httpResponse.getFirstHeader("Upload-Offset"));
    }

    /**
     * Ask the upload link how many bytes it received.
     * @return the Upload-Offset, or -1 if unknown
     */
    private long head(String uploadLink) throws Exception {
        HttpHead head = new HttpHead(uploadLink);
        head.setHeader("Tus-Resumable", TUS_VERSION);
        head.setHeader("Accept", VimeoAccount.ACCEPT);
        httpResponse = httpclient.execute(head);
        EntityUtils.consume(httpResponse.getEntity());
        NULogger.getLogger().log(Level.INFO, "Vimeo HEAD: {0}, Upload-Offset: {1}",
                new Object[]{httpResponse.getStatusLine(), httpResponse.getFirstHeader("Upload-Offset")});
        if (httpResponse.getStatusLine().getStatusCode() != 200) {
            throw new Exception("Vimeo upload check failed: " + httpResponse.getStatusLine());
        }
        return parseOffset(httpResponse.getFirstHeader("Upload-Offset"));
    }

    @Override
    public void run() {
        try {
            if (vimeoAccount.loginsuccessful) {
                host = vimeoAccount.username + " | Vimeo.com";
            } else {
                host = "Vimeo.com";
                uploadInvalid();
                return;
            }

            if (!isVideoFile(file.getName())) {
                throw new NUFileExtensionException(file.getName(), host);
            }
            if (file.length() > maxFileSizeLimit) {
                throw new NUMaxFileSizeException(maxFileSizeLimit, file.getName(), host);
            }

            uploadInitialising();
            String createResponse = createVideo();
            String uploadLink = parseUploadLink(createResponse);
            String videoLink = parseVideoLink(createResponse);
            if (uploadLink == null) {
                throw new Exception("Vimeo did not return a tus upload link: " + createResponse);
            }
            NULogger.getLogger().log(Level.INFO, "Vimeo video: {0}", videoLink);

            uploading();
            long size = file.length();
            long offset = 0;
            for (int attempt = 0; attempt <= MAX_RESUMES; attempt++) {
                try {
                    patch(uploadLink, offset);
                } catch (IOException e) {
                    NULogger.getLogger().log(Level.WARNING, "Vimeo PATCH interrupted: {0}", e.toString());
                }
                //The upload guide verifies the upload with HEAD and resumes from Upload-Offset
                offset = head(uploadLink);
                if (offset == size) {
                    break;
                }
                if (offset < 0 || offset > size) {
                    throw new Exception("Vimeo returned an invalid Upload-Offset: " + offset);
                }
            }
            if (offset != size) {
                throw new Exception("Vimeo received " + offset + " of " + size + " bytes");
            }

            gettingLink();
            downURL = videoLink == null ? UploadStatus.NA.getLocaleSpecificString() : videoLink;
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
