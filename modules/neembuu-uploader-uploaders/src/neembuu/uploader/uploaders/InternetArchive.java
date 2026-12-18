/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.uploaders;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.text.Normalizer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Random;
import java.util.TimeZone;
import java.util.logging.Level;
import java.util.logging.Logger;
import neembuu.uploader.accounts.InternetArchiveAccount;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.interfaces.Account;
import neembuu.uploader.interfaces.UploadStatus;
import neembuu.uploader.interfaces.Uploader;
import neembuu.uploader.interfaces.UploaderAccountNecessary;
import neembuu.uploader.interfaces.abstractimpl.AbstractUploader;
import neembuu.uploader.uploaders.common.FileUtils;
import neembuu.uploader.uploaders.common.MonitoredFileEntity;
import neembuu.uploader.utils.NULogger;
import org.apache.http.Header;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.client.methods.HttpPut;
import org.apache.http.params.CoreProtocolPNames;
import org.apache.http.util.EntityUtils;
import shashaank.smallmodule.SmallModule;

/**
 * Uploads files to the Internet Archive (archive.org) with the IA-S3 API
 * (https://archive.org/developers/ias3.html). Every file becomes a new item:
 * the file is PUT to https://s3.us.archive.org/{identifier}/{filename} with
 * the header x-archive-auto-make-bucket:1, which creates the item.
 * The item page is https://archive.org/details/{identifier}.
 */
@SmallModule(
    exports={InternetArchive.class,InternetArchiveAccount.class},
    interfaces={Uploader.class,Account.class},
    name="Archive.org"
)
public class InternetArchive extends AbstractUploader implements UploaderAccountNecessary {

    InternetArchiveAccount internetArchiveAccount = (InternetArchiveAccount) getAccountsProvider().getAccount("Archive.org");

    static final String S3_ENDPOINT = "https://s3.us.archive.org/";
    static final String DETAILS_URL = "https://archive.org/details/";
    static final String DOWNLOAD_URL = "https://archive.org/download/";

    /** Longest identifier part taken from the file name; the whole identifier stays within the recommended 80 characters. */
    static final int MAX_BASE_LENGTH = 60;
    private static final int MAX_REDIRECTS = 5;
    private static final String SUFFIX_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789";

    private static final String[] VIDEO_EXTENSIONS = {"3gp", "avi", "flv", "m2ts", "m4v", "mkv", "mov", "mp4", "mpeg", "mpg", "mts", "ogv", "ts", "vob", "webm", "wmv"};
    private static final String[] AUDIO_EXTENSIONS = {"aac", "aif", "aiff", "flac", "m4a", "mp3", "oga", "ogg", "opus", "wav", "wma"};
    private static final String[] IMAGE_EXTENSIONS = {"bmp", "gif", "jp2", "jpeg", "jpg", "png", "tif", "tiff", "webp"};
    private static final String[] TEXT_EXTENSIONS = {"djvu", "doc", "docx", "epub", "mobi", "odt", "pdf", "rtf", "txt"};

    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private HttpResponse httpResponse;
    private String responseString;

    public InternetArchive() {
        host = "Archive.org";
        downURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        delURL = UploadStatus.NA.getLocaleSpecificString();
    }

    /**
     * Build an item identifier from the file name and a unique suffix.
     * Identifiers may contain only letters, digits, periods, underscores and
     * dashes, must start with a letter or digit and be at most 100 characters
     * long (https://archive.org/developers/metadata-schema/index.html).
     * @param fileName the name of the uploaded file
     * @param suffix a unique suffix, made only of legal characters
     * @return the identifier
     */
    static String buildIdentifier(String fileName, String suffix) {
        String base = fileName;
        int dot = base.lastIndexOf('.');
        if (dot > 0) {
            base = base.substring(0, dot);
        }
        //Turn accented letters into plain ones (è -> e)
        base = Normalizer.normalize(base, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        base = base.replaceAll("[^A-Za-z0-9._-]+", "-");
        base = base.replaceAll("-{2,}", "-");
        base = base.replaceAll("^[^A-Za-z0-9]+", "");
        if (base.length() > MAX_BASE_LENGTH) {
            base = base.substring(0, MAX_BASE_LENGTH);
        }
        base = base.replaceAll("[^A-Za-z0-9]+$", "");
        if (base.isEmpty()) {
            base = "neembuu-upload";
        }
        return base + "-" + suffix;
    }

    /**
     * Build the unique part of the identifier: the UTC upload time and four
     * random characters, e.g. 20240131235959-k3f9.
     * @param time the upload time in milliseconds
     * @param random the random source
     * @return the suffix
     */
    static String uniqueSuffix(long time, Random random) {
        SimpleDateFormat format = new SimpleDateFormat("yyyyMMddHHmmss", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        StringBuilder sb = new StringBuilder(format.format(new Date(time))).append('-');
        for (int i = 0; i < 4; i++) {
            sb.append(SUFFIX_CHARS.charAt(random.nextInt(SUFFIX_CHARS.length())));
        }
        return sb.toString();
    }

    /**
     * Choose the item mediatype from the file extension.
     * @param extension the file extension
     * @return movies, audio, image, texts or data
     */
    static String mediaTypeFor(String extension) {
        String ext = extension == null ? "" : extension.toLowerCase(Locale.US);
        if (contains(VIDEO_EXTENSIONS, ext)) {
            return "movies";
        }
        if (contains(AUDIO_EXTENSIONS, ext)) {
            return "audio";
        }
        if (contains(IMAGE_EXTENSIONS, ext)) {
            return "image";
        }
        if (contains(TEXT_EXTENSIONS, ext)) {
            return "texts";
        }
        return "data";
    }

    /**
     * Choose the community collection open to every uploader for a mediatype:
     * Community Video, Audio, Images, Texts or Data.
     * @param mediaType the item mediatype
     * @return the collection identifier
     */
    static String collectionFor(String mediaType) {
        if ("movies".equals(mediaType)) {
            return "opensource_movies";
        }
        if ("audio".equals(mediaType)) {
            return "opensource_audio";
        }
        if ("image".equals(mediaType)) {
            return "opensource_image";
        }
        if ("texts".equals(mediaType)) {
            return "opensource";
        }
        return "opensource_media";
    }

    private static boolean contains(String[] values, String value) {
        for (String v : values) {
            if (v.equals(value)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Percent-encode a string as UTF-8, with %20 for spaces.
     */
    static String percentEncode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8")
                    .replace("+", "%20")
                    .replace("*", "%2A")
                    .replace("%7E", "~");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Encode a metadata value for an x-archive-meta-* header. Values with
     * non-ASCII characters or whitespace are sent as uri(percent-encoded UTF-8),
     * as described in https://archive.org/developers/ias3.html.
     * @param value the metadata value
     * @return the header value
     */
    static String metadataHeaderValue(String value) {
        boolean needsQuote = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c > 126 || c < 33) {
                needsQuote = true;
                break;
            }
        }
        return needsQuote ? "uri(" + percentEncode(value) + ")" : value;
    }

    /**
     * @return the IA-S3 URL the file is PUT to
     */
    static String uploadUrl(String identifier, String fileName) {
        return S3_ENDPOINT + identifier + "/" + percentEncode(fileName);
    }

    /**
     * @return the page of the item
     */
    static String detailsUrl(String identifier) {
        return DETAILS_URL + identifier;
    }

    /**
     * @return the direct link of the file in the item
     */
    static String downloadUrl(String identifier, String fileName) {
        return DOWNLOAD_URL + identifier + "/" + percentEncode(fileName);
    }

    /**
     * Read the S3 error document returned by IA-S3, e.g.
     * {@code <Error><Code>InvalidAccessKeyId</Code><Message>...</Message></Error>}.
     * @param body the response body
     * @return "Code: Message", or null if the body is not an S3 error
     */
    static String parseError(String body) {
        if (body == null) {
            return null;
        }
        String code = between(body, "<Code>", "</Code>");
        String message = between(body, "<Message>", "</Message>");
        if (code == null && message == null) {
            return null;
        }
        if (code == null) {
            return message;
        }
        return message == null ? code : code + ": " + message;
    }

    private static String between(String s, String start, String end) {
        int from = s.indexOf(start);
        if (from < 0) {
            return null;
        }
        from += start.length();
        int to = s.indexOf(end, from);
        return to < 0 ? null : s.substring(from, to);
    }

    private HttpPut createPut(String url, String mediaType, String collection) {
        HttpPut put = new HttpPut(url);
        put.setHeader("authorization", InternetArchiveAccount.authorizationHeader(
                internetArchiveAccount.getAccessKey(), internetArchiveAccount.getSecretKey()));
        put.setHeader("x-archive-auto-make-bucket", "1");
        put.setHeader("x-archive-size-hint", String.valueOf(file.length()));
        put.setHeader("x-archive-meta-mediatype", mediaType);
        put.setHeader("x-archive-meta01-collection", collection);
        put.setHeader("x-archive-meta-title", metadataHeaderValue(file.getName()));
        //Let the server refuse the request (bad keys, taken identifier) before the body is sent
        put.getParams().setBooleanParameter(CoreProtocolPNames.USE_EXPECT_CONTINUE, true);
        MonitoredFileEntity entity = createMonitoredFileEntity();
        entity.setContentType("application/octet-stream");
        put.setEntity(entity);
        return put;
    }

    @Override
    public void run() {
        try {
            if (!internetArchiveAccount.loginsuccessful) {
                host = "Archive.org";
                uploadInvalid();
                return;
            }

            uploadInitialising();
            String identifier = buildIdentifier(file.getName(), uniqueSuffix(System.currentTimeMillis(), new Random()));
            String mediaType = mediaTypeFor(FileUtils.getFileExtension(file));
            String collection = collectionFor(mediaType);
            String url = uploadUrl(identifier, file.getName());
            NULogger.getLogger().log(Level.INFO, "Archive.org item: {0}, mediatype: {1}, collection: {2}",
                    new Object[]{identifier, mediaType, collection});

            uploading();
            int status = 0;
            for (int i = 0; i <= MAX_REDIRECTS; i++) {
                HttpPut put = createPut(url, mediaType, collection);
                NULogger.getLogger().log(Level.INFO, "executing request {0}", put.getRequestLine());
                httpResponse = httpclient.execute(put);
                status = httpResponse.getStatusLine().getStatusCode();
                responseString = httpResponse.getEntity() == null ? "" : EntityUtils.toString(httpResponse.getEntity());
                Header location = httpResponse.getFirstHeader("Location");
                //IA-S3 redirects with 307 more often than Amazon S3 does; repeat the PUT there
                if ((status == 307 || status == 308) && location != null) {
                    url = location.getValue();
                    NULogger.getLogger().log(Level.INFO, "Archive.org redirect to {0}", url);
                    continue;
                }
                break;
            }
            NULogger.getLogger().info(httpResponse.getStatusLine().toString());

            if (status != 200) {
                String error = parseError(responseString);
                throw new Exception("Archive.org upload failed (" + httpResponse.getStatusLine() + "): "
                        + (error == null ? responseString : error));
            }

            gettingLink();
            downURL = detailsUrl(identifier);
            delURL = UploadStatus.NA.getLocaleSpecificString();
            NULogger.getLogger().log(Level.INFO, "Download link : {0}", downURL);
            NULogger.getLogger().log(Level.INFO, "Direct link : {0} (available after archive.org processes the item)",
                    downloadUrl(identifier, file.getName()));
            uploadFinished();
        } catch (Exception e) {
            Logger.getLogger(getClass().getName()).log(Level.SEVERE, null, e);
            uploadFailed();
        }
    }
}
