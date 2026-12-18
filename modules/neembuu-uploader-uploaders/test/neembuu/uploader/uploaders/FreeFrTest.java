package neembuu.uploader.uploaders;

import java.util.Arrays;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how FreeFr builds the requests of the Free Transfert API and reads its
 * answers. The formats are those of the transfert.free.fr web app (December
 * 2026): {@code POST /transfers}, {@code GET} and {@code PUT /transfers/{key}/chunk};
 * the keys and URLs below are made up.
 */
public class FreeFrTest {

    private static final String CREATE_TRANSFER_ANSWER =
            "{\"transferKey\":\"AbCdEf12\",\"uploadKey\":\"0f1e2d3c-upload\",\"deleteKey\":\"9a8b7c6d-delete\"}";

    /** Answer of the API to an unknown transfer (as served by api.scw.iliad.fr). */
    private static final String NOT_FOUND_ANSWER = "{\"message\":\"Not Found\",\"statusCode\":404}";

    private static final String CHUNK_ANSWER =
            "{\"files\":[{\"path\":\"movie.mkv\",\"parts\":["
            + "{\"url\":\"https://s3.example.invalid/bucket/movie.mkv?partNumber=1&uploadId=u1&X-Amz-Signature=s1\",\"partId\":1,\"partSize\":104857600},"
            + "{\"url\":\"https://s3.example.invalid/bucket/movie.mkv?partNumber=2&uploadId=u1&X-Amz-Signature=s2\",\"partId\":2,\"partSize\":104857600}"
            + "]}]}";

    @Test
    public void testCreateTransferBody() throws Exception {
        JSONObject body = new JSONObject(FreeFr.createTransferBody("my \"file\".zip", 1234L));
        assertEquals(7, body.getInt("availability"));
        JSONArray files = body.getJSONArray("files");
        assertEquals(1, files.length());
        assertEquals("my \"file\".zip", files.getJSONObject(0).getString("path"));
        assertEquals(1234L, files.getJSONObject(0).getLong("size"));
        assertEquals("application/octet-stream", files.getJSONObject(0).getString("mimetype"));
        assertFalse(body.has("password"));
    }

    @Test
    public void testParseTransfer() throws Exception {
        FreeFr.Transfer transfer = FreeFr.parseTransfer(CREATE_TRANSFER_ANSWER);
        assertEquals("AbCdEf12", transfer.transferKey);
        assertEquals("0f1e2d3c-upload", transfer.uploadKey);
        assertEquals("9a8b7c6d-delete", transfer.deleteKey);
    }

    @Test
    public void testParseTransferFailsWithoutKeys() {
        try {
            FreeFr.parseTransfer("{\"error\":{\"message\":\"availability must be one of 1, 2, 7\",\"errorType\":\"VALIDATION\"}}");
            fail("A transfer without keys must be refused");
        } catch (Exception ex) {
            assertTrue(ex.getMessage(), ex.getMessage().contains("availability must be one of 1, 2, 7"));
        }
    }

    @Test
    public void testParseChunkFiles() throws Exception {
        List<FreeFr.ChunkFile> files = FreeFr.parseChunkFiles(CHUNK_ANSWER);
        assertEquals(1, files.size());
        assertEquals("movie.mkv", files.get(0).path);
        assertEquals(2, files.get(0).parts.size());
        FreeFr.Part second = files.get(0).parts.get(1);
        assertEquals(2, second.partId);
        assertEquals(104857600L, second.partSize);
        assertTrue(second.url.startsWith("https://s3.example.invalid/bucket/movie.mkv?partNumber=2"));
    }

    /** When every part is sent the API answers no files (or an empty list): the upload is over. */
    @Test
    public void testParseChunkFilesWhenNothingIsLeft() throws Exception {
        assertTrue(FreeFr.parseChunkFiles("{\"files\":[]}").isEmpty());
        assertTrue(FreeFr.parseChunkFiles("{}").isEmpty());
        assertTrue(FreeFr.parseChunkFiles("").isEmpty());
    }

    @Test(expected = Exception.class)
    public void testParseChunkFilesRefusesPartWithoutUrl() throws Exception {
        FreeFr.parseChunkFiles("{\"files\":[{\"path\":\"a\",\"parts\":[{\"partId\":1,\"partSize\":10}]}]}");
    }

    @Test
    public void testPartOffsetAndLength() throws Exception {
        long fileSize = 250L * 1024 * 1024;
        FreeFr.Part first = new FreeFr.Part("u", 1, 104857600L);
        FreeFr.Part third = new FreeFr.Part("u", 3, 104857600L);
        assertEquals(0L, FreeFr.partOffset(first));
        assertEquals(104857600L, FreeFr.partLength(first, fileSize));
        assertEquals(209715200L, FreeFr.partOffset(third));
        assertEquals(fileSize - 209715200L, FreeFr.partLength(third, fileSize));
    }

    @Test(expected = Exception.class)
    public void testPartAfterEndOfFileIsRefused() throws Exception {
        FreeFr.partLength(new FreeFr.Part("u", 3, 100L), 200L);
    }

    @Test
    public void testCompletedFile() throws Exception {
        List<FreeFr.Part> parts = Arrays.asList(new FreeFr.Part("u1", 1, 10L), new FreeFr.Part("u2", 2, 10L));
        JSONObject file = FreeFr.completedFile("movie.mkv", parts, Arrays.asList("\"etag-1\"", "\"etag-2\""));
        assertEquals("movie.mkv", file.getString("path"));
        JSONArray completed = file.getJSONArray("parts");
        assertEquals(2, completed.length());
        assertEquals(2, completed.getJSONObject(1).getInt("PartNumber"));
        assertEquals("\"etag-2\"", completed.getJSONObject(1).getString("ETag"));
    }

    @Test
    public void testApiErrorMessage() {
        assertEquals("Not Found", FreeFr.apiErrorMessage(NOT_FOUND_ANSWER));
        assertEquals("Too many", FreeFr.apiErrorMessage("{\"error\":{\"message\":\"Too many\",\"errorType\":\"RATE\"}}"));
        assertEquals("<html>Bad gateway</html>", FreeFr.apiErrorMessage("<html>Bad gateway</html>"));
        assertEquals("", FreeFr.apiErrorMessage(""));
    }

    @Test
    public void testLinks() throws Exception {
        assertEquals("https://transfert.free.fr/AbCdEf12", FreeFr.downloadLink("AbCdEf12"));
        assertEquals("https://transfert.free.fr/delete/AbCdEf12?delete=9a8b7c6d-delete",
                FreeFr.deleteLink("AbCdEf12", "9a8b7c6d-delete"));
    }
}
