/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.uploaders;

import shashaank.smallmodule.SmallModule;
import neembuu.uploader.interfaces.Uploader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.uploaders.NUMaxFileSizeException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpGet;
import neembuu.uploader.httpclient.httprequest.NUHttpPost;
import neembuu.uploader.interfaces.UploadStatus;
import neembuu.uploader.interfaces.abstractimpl.AbstractUploader;
import neembuu.uploader.uploaders.common.CommonUploaderTasks;
import neembuu.uploader.utils.NULogger;
import org.apache.http.Header;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.client.methods.HttpPut;
import org.apache.http.client.methods.HttpRequestBase;
import org.apache.http.entity.AbstractHttpEntity;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.util.EntityUtils;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Free Transfert (https://transfert.free.fr/), the file transfer service of
 * Free that replaced dl.free.fr.
 * <p>
 * Anonymous upload through the API the web app uses
 * (https://api.scw.iliad.fr/freetransfert/v2):
 * <ol>
 * <li>{@code POST /transfers} with the file list: answers the transfer key,
 * the upload key and the delete key;</li>
 * <li>{@code GET /transfers/{key}/chunk} (header {@code x-upload-key}): the
 * presigned URLs of the next parts to send;</li>
 * <li>{@code PUT} of every part to its URL, keeping the {@code ETag} it
 * answers;</li>
 * <li>{@code PUT /transfers/{key}/chunk} with the part numbers and ETags;</li>
 * <li>again from step 2, until the API has no more parts to ask for.</li>
 * </ol>
 * The download link is {@code https://transfert.free.fr/{key}}, the delete
 * link {@code https://transfert.free.fr/delete/{key}?delete={deleteKey}}.
 *
 * @author Paralytic
 */
@SmallModule(
    exports={FreeFr.class},
    interfaces={Uploader.class},
    name="transfert.free.fr"
)
public class FreeFr extends AbstractUploader{

    static final String API_URL = "https://api.scw.iliad.fr/freetransfert/v2";
    static final String SITE_URL = "https://transfert.free.fr";
    /** Days the transfer is kept: 1, 2 or 7 for those who are not Free subscribers. */
    static final int AVAILABILITY_DAYS = 7;
    /** 10 GB: the limit of a transfer for those who are not Free subscribers. */
    static final long MAX_FILE_SIZE = 10L * 1024 * 1024 * 1024;
    private static final String MIME_TYPE = "application/octet-stream";
    private static final int PART_TRIES = 3;

    private final HttpClient httpclient = NUHttpClient.getHttpClient();

    private String downloadlink = "";
    private String deletelink = "";

    public FreeFr() {
        downURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        delURL = UploadStatus.PLEASEWAIT.getLocaleSpecificString();
        host = "transfert.free.fr";
        maxFileSizeLimit = MAX_FILE_SIZE;
    }

    @Override
    public void run() {
        try {
            if (file.length() > maxFileSizeLimit) {
                throw new NUMaxFileSizeException(maxFileSizeLimit, file.getName(), host);
            }
            uploadInitialising();

            // 1. Create the transfer
            NUHttpPost createPost = new NUHttpPost(API_URL + "/transfers");
            jsonHeaders(createPost);
            createPost.setEntity(new StringEntity(createTransferBody(file.getName(), file.length()), ContentType.APPLICATION_JSON));
            String response = execute(createPost, "create the transfer");
            Transfer transfer = parseTransfer(response);
            NULogger.getLogger().log(Level.INFO, "Free Transfert: transfer {0} created", transfer.transferKey);

            // 2-5. Send the parts the API asks for, until it asks for no more
            uploading();
            Set<Integer> sentParts = new HashSet<Integer>();
            long sentBytes = 0;
            List<ChunkFile> chunkFiles = getChunk(transfer);
            while (!chunkFiles.isEmpty()) {
                JSONArray completed = new JSONArray();
                boolean progress = false;
                for (ChunkFile chunkFile : chunkFiles) {
                    List<String> etags = new ArrayList<String>();
                    for (Part part : chunkFile.parts) {
                        long length = partLength(part, file.length());
                        etags.add(sendPart(part, partOffset(part), length, sentBytes));
                        sentBytes += length;
                        progress |= sentParts.add(part.partId);
                    }
                    completed.put(completedFile(chunkFile.path, chunkFile.parts, etags));
                }
                if (!progress) {
                    throw new Exception("Free Transfert asked again for parts that were already sent");
                }

                HttpPut completePut = new HttpPut(API_URL + "/transfers/" + transfer.transferKey + "/chunk");
                jsonHeaders(completePut);
                completePut.setHeader("x-upload-key", transfer.uploadKey);
                completePut.setEntity(new StringEntity(new JSONObject().put("files", completed).toString(), ContentType.APPLICATION_JSON));
                execute(completePut, "complete the parts");

                chunkFiles = getChunk(transfer);
            }

            gettingLink();
            downloadlink = downloadLink(transfer.transferKey);
            deletelink = deleteLink(transfer.transferKey, transfer.deleteKey);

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

    /**
     * Ask the API for the next parts to send.
     * @return the files with their parts, empty when everything is sent.
     */
    private List<ChunkFile> getChunk(Transfer transfer) throws Exception {
        NUHttpGet get = new NUHttpGet(API_URL + "/transfers/" + transfer.transferKey + "/chunk");
        get.setHeader("Accept", "application/json");
        get.setHeader("x-upload-key", transfer.uploadKey);
        return parseChunkFiles(execute(get, "get the upload URLs"));
    }

    /**
     * Send a part of the file to its presigned URL, trying again if it fails.
     * @return the ETag of the part.
     */
    private String sendPart(Part part, long offset, long length, long sentBytes) throws Exception {
        Exception last = null;
        for (int attempt = 1; attempt <= PART_TRIES; attempt++) {
            HttpPut put = new HttpPut(part.url);
            put.setEntity(new FilePartEntity(file, offset, length, file.length(), sentBytes, uploadProgress, speed));
            try {
                HttpResponse httpResponse = httpclient.execute(put);
                int status = httpResponse.getStatusLine().getStatusCode();
                Header etag = httpResponse.getFirstHeader("ETag");
                EntityUtils.consume(httpResponse.getEntity());
                if (status == 200 && etag != null && !etag.getValue().isEmpty()) {
                    return etag.getValue();
                }
                last = new Exception("Part " + part.partId + ": HTTP " + status + (etag == null ? ", no ETag" : ""));
            } catch (IOException ex) {
                put.abort();
                last = ex;
            }
            NULogger.getLogger().log(Level.WARNING, "Free Transfert: try {0} of part {1} failed: {2}",
                    new Object[]{attempt, part.partId, last.getMessage()});
        }
        throw last;
    }

    /**
     * Execute a request to the API.
     * @return the body of the answer.
     * @throws Exception with the API's message if the request failed.
     */
    private String execute(HttpRequestBase request, String step) throws Exception {
        NULogger.getLogger().log(Level.INFO, "executing request {0}", request.getRequestLine());
        HttpResponse httpResponse = httpclient.execute(request);
        int status = httpResponse.getStatusLine().getStatusCode();
        String body = httpResponse.getEntity() == null ? "" : EntityUtils.toString(httpResponse.getEntity(), "UTF-8");
        if (status < 200 || status >= 300) {
            throw new Exception("Free Transfert could not " + step + ": HTTP " + status + " " + apiErrorMessage(body));
        }
        return body;
    }

    private static void jsonHeaders(HttpRequestBase request) {
        request.setHeader("Accept", "application/json");
        request.setHeader("Origin", SITE_URL);
        request.setHeader("Referer", SITE_URL + "/");
    }

    /**
     * The body of {@code POST /transfers} for one file, as the web app sends it
     * when the transfer is a link (no recipients) without password.
     */
    static String createTransferBody(String fileName, long size) throws Exception {
        JSONObject fileJson = new JSONObject();
        fileJson.put("path", fileName);
        fileJson.put("size", size);
        fileJson.put("mimetype", MIME_TYPE);
        JSONObject body = new JSONObject();
        body.put("availability", AVAILABILITY_DAYS);
        body.put("files", new JSONArray().put(fileJson));
        return body.toString();
    }

    /**
     * Read the answer of {@code POST /transfers}.
     * @throws Exception if it has no transfer key or upload key.
     */
    static Transfer parseTransfer(String response) throws Exception {
        JSONObject json = new JSONObject(response);
        Transfer transfer = new Transfer(json.optString("transferKey"), json.optString("uploadKey"), json.optString("deleteKey"));
        if (transfer.transferKey.isEmpty() || transfer.uploadKey.isEmpty()) {
            throw new Exception("Free Transfert did not create the transfer: " + apiErrorMessage(response));
        }
        return transfer;
    }

    /**
     * Read the answer of {@code GET /transfers/{key}/chunk}.
     * @return the files with the parts to send; empty when there are none left.
     */
    static List<ChunkFile> parseChunkFiles(String response) throws Exception {
        List<ChunkFile> chunkFiles = new ArrayList<ChunkFile>();
        if (response == null || response.trim().isEmpty()) {
            return chunkFiles;
        }
        JSONArray files = new JSONObject(response).optJSONArray("files");
        if (files == null) {
            return chunkFiles;
        }
        for (int i = 0; i < files.length(); i++) {
            JSONObject fileJson = files.getJSONObject(i);
            JSONArray partsJson = fileJson.optJSONArray("parts");
            List<Part> parts = new ArrayList<Part>();
            for (int j = 0; partsJson != null && j < partsJson.length(); j++) {
                JSONObject partJson = partsJson.getJSONObject(j);
                Part part = new Part(partJson.optString("url"), partJson.optInt("partId"), partJson.optLong("partSize"));
                if (part.url.isEmpty() || part.partId < 1 || part.partSize < 1) {
                    throw new Exception("Free Transfert sent an invalid part: " + partJson);
                }
                parts.add(part);
            }
            if (!parts.isEmpty()) {
                chunkFiles.add(new ChunkFile(fileJson.optString("path"), parts));
            }
        }
        return chunkFiles;
    }

    /** Where a part starts in the file: parts are numbered from 1 and all have the same size but the last. */
    static long partOffset(Part part) {
        return (part.partId - 1) * part.partSize;
    }

    /**
     * How many bytes of the file a part holds.
     * @throws Exception if the part starts after the end of the file.
     */
    static long partLength(Part part, long fileSize) throws Exception {
        long offset = partOffset(part);
        if (offset >= fileSize && !(offset == 0 && fileSize == 0)) {
            throw new Exception("Part " + part.partId + " starts after the end of the file");
        }
        return Math.min(part.partSize, fileSize - offset);
    }

    /** A file of the body of {@code PUT /transfers/{key}/chunk}. */
    static JSONObject completedFile(String path, List<Part> parts, List<String> etags) throws Exception {
        JSONArray partsJson = new JSONArray();
        for (int i = 0; i < parts.size(); i++) {
            JSONObject partJson = new JSONObject();
            partJson.put("PartNumber", parts.get(i).partId);
            partJson.put("ETag", etags.get(i));
            partsJson.put(partJson);
        }
        JSONObject fileJson = new JSONObject();
        fileJson.put("path", path);
        fileJson.put("parts", partsJson);
        return fileJson;
    }

    /**
     * The message of an error answer of the API: {@code {"message":...}} or
     * {@code {"error":{"message":...}}}; the answer itself if it is not JSON.
     */
    static String apiErrorMessage(String response) {
        if (response == null || response.trim().isEmpty()) {
            return "";
        }
        try {
            JSONObject json = new JSONObject(response);
            JSONObject error = json.optJSONObject("error");
            if (error != null && !error.optString("message").isEmpty()) {
                return error.optString("message");
            }
            Object message = json.opt("message");
            if (message != null) {
                return message.toString();
            }
        } catch (Exception ex) {
            // not JSON
        }
        return response.length() > 200 ? response.substring(0, 200) : response;
    }

    static String downloadLink(String transferKey) throws UnsupportedEncodingException {
        return SITE_URL + "/" + URLEncoder.encode(transferKey, "UTF-8");
    }

    static String deleteLink(String transferKey, String deleteKey) throws UnsupportedEncodingException {
        if (deleteKey == null || deleteKey.isEmpty()) {
            return UploadStatus.NA.getLocaleSpecificString();
        }
        return SITE_URL + "/delete/" + URLEncoder.encode(transferKey, "UTF-8") + "?delete=" + URLEncoder.encode(deleteKey, "UTF-8");
    }

    /** The keys of a transfer. */
    static final class Transfer {
        final String transferKey;
        final String uploadKey;
        final String deleteKey;

        Transfer(String transferKey, String uploadKey, String deleteKey) {
            this.transferKey = transferKey;
            this.uploadKey = uploadKey;
            this.deleteKey = deleteKey;
        }
    }

    /** A file of the answer of {@code GET /transfers/{key}/chunk}. */
    static final class ChunkFile {
        final String path;
        final List<Part> parts;

        ChunkFile(String path, List<Part> parts) {
            this.path = path;
            this.parts = parts;
        }
    }

    /** A part to send: its presigned URL, its number (from 1) and the size of the parts. */
    static final class Part {
        final String url;
        final int partId;
        final long partSize;

        Part(String url, int partId, long partSize) {
            this.url = url;
            this.partId = partId;
            this.partSize = partSize;
        }
    }

    /**
     * The bytes {@code offset} to {@code offset + length} of a file, read from
     * the disk while they are sent. The progress is the one of the whole file.
     */
    static final class FilePartEntity extends AbstractHttpEntity {
        private static final int BUFFER_SIZE = 64 * 1024;
        private final File file;
        private final long offset;
        private final long length;
        private final long totalSize;
        private final long sentBefore;
        private final AtomicInteger progress;
        private final StringBuffer speed;

        FilePartEntity(File file, long offset, long length, long totalSize, long sentBefore,
                AtomicInteger progress, StringBuffer speed) {
            this.file = file;
            this.offset = offset;
            this.length = length;
            this.totalSize = totalSize;
            this.sentBefore = sentBefore;
            this.progress = progress;
            this.speed = speed;
        }

        @Override
        public boolean isRepeatable() {
            return true;
        }

        @Override
        public long getContentLength() {
            return length;
        }

        @Override
        public InputStream getContent() throws IOException {
            final RandomAccessFile in = new RandomAccessFile(file, "r");
            in.seek(offset);
            return new InputStream() {
                private long remaining = length;

                @Override
                public int read() throws IOException {
                    if (remaining <= 0) {
                        return -1;
                    }
                    int b = in.read();
                    if (b != -1) {
                        remaining--;
                    }
                    return b;
                }

                @Override
                public int read(byte[] b, int off, int len) throws IOException {
                    if (remaining <= 0) {
                        return -1;
                    }
                    int read = in.read(b, off, (int) Math.min(len, remaining));
                    if (read > 0) {
                        remaining -= read;
                    }
                    return read;
                }

                @Override
                public void close() throws IOException {
                    in.close();
                }
            };
        }

        @Override
        public void writeTo(OutputStream out) throws IOException {
            RandomAccessFile in = new RandomAccessFile(file, "r");
            try {
                in.seek(offset);
                byte[] buffer = new byte[BUFFER_SIZE];
                long remaining = length;
                long lastSpeedTime = System.currentTimeMillis();
                long bytesSinceSpeed = 0;
                while (remaining > 0) {
                    int read = in.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                    if (read == -1) {
                        throw new IOException("The file is shorter than expected");
                    }
                    out.write(buffer, 0, read);
                    remaining -= read;
                    bytesSinceSpeed += read;
                    if (progress != null && totalSize > 0) {
                        progress.set((int) ((sentBefore + length - remaining) * 100 / totalSize));
                    }
                    long now = System.currentTimeMillis();
                    if (speed != null && now - lastSpeedTime >= 1000) {
                        speed.setLength(0);
                        speed.append(CommonUploaderTasks.getSpeed(bytesSinceSpeed));
                        lastSpeedTime = now;
                        bytesSinceSpeed = 0;
                    }
                }
                out.flush();
            } finally {
                in.close();
            }
        }

        @Override
        public boolean isStreaming() {
            return false;
        }
    }
}
