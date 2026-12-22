package neembuu.uploader.httpclient;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.proxy.NUProxyException;
import neembuu.uploader.exceptions.proxy.NUProxyHostException;
import neembuu.uploader.exceptions.proxy.NUProxyPortException;
import org.apache.http.HttpHost;
import org.apache.http.client.HttpClient;
import org.apache.http.conn.params.ConnRoutePNames;
import org.junit.After;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * The proxy setting reaches every client, and a proxy that doesn't work is
 * not used. These tests don't need the internet.
 */
public class NUHttpClientProxyTest {

    @After
    public void connectDirectly() {
        NUHttpClient.resetProxy();
    }

    private static Object proxyOf(HttpClient client) {
        return client.getParams().getParameter(ConnRoutePNames.DEFAULT_PROXY);
    }

    @Test
    public void testProxyReachesSharedAndNewClients() throws Exception {
        NUHttpClient.useProxy("proxy.example", "3128");
        HttpHost expected = new HttpHost("proxy.example", 3128);
        assertEquals(expected, NUHttpClient.getProxy());
        assertEquals(expected, proxyOf(NUHttpClient.getHttpClient()));
        assertEquals(expected, proxyOf(NUHttpClient.newHttpClient()));
    }

    @Test
    public void testResetProxyConnectsDirectly() throws Exception {
        NUHttpClient.useProxy("proxy.example", "3128");
        NUHttpClient.resetProxy();
        assertNull(NUHttpClient.getProxy());
        assertNull(proxyOf(NUHttpClient.getHttpClient()));
        assertNull(proxyOf(NUHttpClient.newHttpClient()));
    }

    @Test
    public void testSpacesAroundTheSettingsAreIgnored() throws Exception {
        NUHttpClient.useProxy(" proxy.example ", " 3128 ");
        assertEquals(new HttpHost("proxy.example", 3128), NUHttpClient.getProxy());
    }

    @Test(expected = NUProxyHostException.class)
    public void testEmptyHostIsRefused() throws Exception {
        NUHttpClient.useProxy("  ", "3128");
    }

    @Test
    public void testWrongPortsAreRefused() throws Exception {
        for (String port : new String[]{"", "abc", "0", "-1", "65536"}) {
            try {
                NUHttpClient.useProxy("proxy.example", port);
                fail("Port accepted: " + port);
            } catch (NUProxyPortException expected) {
            }
        }
        assertNull(NUHttpClient.getProxy());
    }

    @Test
    public void testProxyThatIsDownIsNotUsed() throws Exception {
        int closedPort;
        try (ServerSocket server = new ServerSocket(0)) {
            closedPort = server.getLocalPort();
        }
        assertNotUsed(closedPort);
    }

    /**
     * A proxy that answers with its own error, here because it wants a
     * password, doesn't pass the check.
     */
    @Test
    public void testProxyThatRefusesIsNotUsed() throws Exception {
        try (final ServerSocket server = new ServerSocket(0)) {
            Thread proxy = new Thread() {
                @Override public void run() {
                    try (Socket socket = server.accept()) {
                        BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), "US-ASCII"));
                        String line;
                        while ((line = in.readLine()) != null && !line.isEmpty()) {
                            // read the request headers
                        }
                        OutputStream out = socket.getOutputStream();
                        out.write(("HTTP/1.1 407 Proxy Authentication Required\r\n"
                                + "Proxy-Authenticate: Basic realm=\"test\"\r\n"
                                + "Content-Length: 0\r\n\r\n").getBytes("US-ASCII"));
                        out.flush();
                    } catch (Exception ignored) {
                    }
                }
            };
            proxy.setDaemon(true);
            proxy.start();
            assertNotUsed(server.getLocalPort());
        }
    }

    private static void assertNotUsed(int port) throws Exception {
        NUHttpClient.useProxy("proxy.example", "3128");
        HttpHost before = NUHttpClient.getProxy();
        try {
            NUHttpClient.setProxy("127.0.0.1", String.valueOf(port));
            fail("A proxy that doesn't work was accepted");
        } catch (NUProxyException expected) {
            assertEquals(NUException.INVALID_PROXY, expected.getMessage());
        }
        assertEquals(before, NUHttpClient.getProxy());
        assertEquals(before, proxyOf(NUHttpClient.getHttpClient()));
    }
}
