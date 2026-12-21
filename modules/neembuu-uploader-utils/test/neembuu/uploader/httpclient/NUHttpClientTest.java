package neembuu.uploader.httpclient;

import org.apache.http.client.HttpClient;
import org.apache.http.params.HttpConnectionParams;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests the timeouts of the HTTP client that every plugin uses.
 */
public class NUHttpClientTest {

    @Test
    public void testNewHttpClientHasConnectTimeout() {
        HttpClient client = NUHttpClient.newHttpClient();
        assertEquals(30000, HttpConnectionParams.getConnectionTimeout(client.getParams()));
    }

    @Test
    public void testSharedHttpClientHasConnectTimeout() {
        HttpClient client = NUHttpClient.getHttpClient();
        assertEquals(NUHttpClient.CONNECT_TIMEOUT_MILLIS, HttpConnectionParams.getConnectionTimeout(client.getParams()));
    }

    /**
     * No read timeout: a host may take minutes to answer after a large upload.
     */
    @Test
    public void testNewHttpClientHasNoReadTimeout() {
        HttpClient client = NUHttpClient.newHttpClient();
        assertEquals(0, HttpConnectionParams.getSoTimeout(client.getParams()));
    }
}
