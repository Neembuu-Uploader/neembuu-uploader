package neembuu.uploader.uploaders.api._mega;

import java.io.IOException;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests how MegaApi reads API and upload server answers, offline. Response
 * shapes follow the MEGA SDK (src/commands.cpp, src/transferslot.cpp) and
 * go-mega (messages.go); keys and session ids are the MegaCryptoTest vectors.
 */
public class MegaApiTest {

    private static int errorCode(String body) {
        try {
            MegaApi.parseResponse(body);
        } catch (MegaApiException ex) {
            return ex.getCode();
        }
        fail("No error for " + body);
        return 0;
    }

    @Test
    public void testParseResponseObject() throws Exception {
        Object r = MegaApi.parseResponse("[{\"p\":\"https://gfs270n101.userstorage.mega.co.nz/ul/abc\"}]");
        assertEquals("https://gfs270n101.userstorage.mega.co.nz/ul/abc", ((JSONObject) r).getString("p"));
    }

    @Test
    public void testParseResponseString() throws Exception {
        assertEquals("AbCdEfGh", MegaApi.parseResponse("[\"AbCdEfGh\"]"));
    }

    @Test
    public void testParseResponseErrors() {
        assertEquals(MegaApiException.EAGAIN, errorCode("-3"));
        assertEquals(MegaApiException.ENOENT, errorCode("[-9]"));
        assertEquals(MegaApiException.EMFAREQUIRED, errorCode("[-26]"));
        assertEquals(MegaApiException.ESID, errorCode(" -15\n"));
        assertEquals(MegaApiException.EOVERQUOTA, errorCode("[{\"err\":-17}]"));
        assertEquals(MegaApiException.EINTERNAL, errorCode("<html>busy</html>"));
        assertEquals(MegaApiException.EINTERNAL, errorCode("[]"));
    }

    @Test
    public void testParseResponseZeroIsOk() throws Exception {
        assertEquals(0, ((Number) MegaApi.parseResponse("[0]")).intValue());
        assertEquals(0, ((Number) MegaApi.parseResponse("0")).intValue());
    }

    @Test
    public void testErrorNames() {
        assertEquals("ENOENT", MegaApiException.name(-9));
        assertEquals("EMFAREQUIRED", MegaApiException.name(-26));
        assertEquals("UNKNOWN", MegaApiException.name(-99));
    }

    @Test
    public void testSessionFromLoginWithTsid() throws Exception {
        JSONObject login = new JSONObject()
                .put("k", MegaCryptoTest.ENCRYPTED_MASTER_KEY).put("tsid", MegaCryptoTest.TSID).put("u", "abcdefghijk");
        MegaSession s = MegaApi.sessionFromLogin(login, MegaCryptoTest.PASSWORD_KEY);
        assertEquals(MegaCryptoTest.TSID, s.getSessionId());
        assertArrayEquals(MegaCryptoTest.MASTER_KEY, s.getMasterKey());
    }

    @Test
    public void testSessionFromLoginWithCsid() throws Exception {
        JSONObject login = new JSONObject().put("k", MegaCryptoTest.ENCRYPTED_MASTER_KEY)
                .put("csid", MegaCryptoTest.CSID_A).put("privk", MegaCryptoTest.PRIVK).put("u", "abcdefghijk");
        MegaSession s = MegaApi.sessionFromLogin(login, MegaCryptoTest.PASSWORD_KEY);
        assertEquals(MegaCryptoTest.SID_A, s.getSessionId());
        assertEquals("MegaSession", s.toString());
    }

    @Test
    public void testSessionFromLoginWrongPassword() throws Exception {
        JSONObject login = new JSONObject()
                .put("k", MegaCryptoTest.ENCRYPTED_MASTER_KEY).put("tsid", MegaCryptoTest.TSID);
        try {
            MegaApi.sessionFromLogin(login, MegaCryptoTest.MASTER_KEY);
            fail("A wrong password key must not give a session");
        } catch (MegaApiException ex) {
            assertEquals(MegaApiException.ENOENT, ex.getCode());
        }
    }

    @Test
    public void testFindRootHandle() throws Exception {
        JSONObject fs = new JSONObject().put("f", new JSONArray()
                .put(new JSONObject().put("h", "inboxHnd").put("t", 3))
                .put(new JSONObject().put("h", "rootHndl").put("t", 2).put("p", ""))
                .put(new JSONObject().put("h", "binHandl").put("t", 4))
                .put(new JSONObject().put("h", "fileHndl").put("t", 0).put("p", "rootHndl")));
        assertEquals("rootHndl", MegaApi.findRootHandle(fs));
        assertNull(MegaApi.findRootHandle(new JSONObject().put("f", new JSONArray())));
        assertNull(MegaApi.findRootHandle(new JSONObject()));
    }

    @Test
    public void testFindNewNodeHandle() throws Exception {
        JSONObject res = new JSONObject().put("f", new JSONArray()
                .put(new JSONObject().put("h", "newNode1").put("t", 0).put("p", "rootHndl")));
        assertEquals("newNode1", MegaApi.findNewNodeHandle(res));
        assertNull(MegaApi.findNewNodeHandle(new JSONObject()));
    }

    @Test
    public void testParseChunkResponse() throws Exception {
        assertNull(MegaApi.parseChunkResponse(new byte[0]));
        assertNull(MegaApi.parseChunkResponse("0".getBytes()));
        String token = "Tm9kZVRva2VuMTIzNDU2Nzg5MDEyMzQ1Njc4OTAxMjM0NTY3";
        assertEquals(token, MegaApi.parseChunkResponse(token.getBytes()));
        // A 36 byte binary token is base64url encoded.
        byte[] binary = new byte[36];
        for (int i = 0; i < binary.length; i++) {
            binary[i] = (byte) (0xC0 + i);
        }
        assertEquals(MegaCrypto.base64UrlEncode(binary), MegaApi.parseChunkResponse(binary));
    }

    @Test
    public void testParseChunkResponseError() throws IOException {
        try {
            MegaApi.parseChunkResponse("-14".getBytes());
            fail();
        } catch (MegaApiException ex) {
            assertEquals(MegaApiException.EKEY, ex.getCode());
        }
    }

    @Test(expected = IOException.class)
    public void testParseChunkResponseGarbage() throws Exception {
        MegaApi.parseChunkResponse("<html>502 Bad Gateway</html>".getBytes());
    }
}
