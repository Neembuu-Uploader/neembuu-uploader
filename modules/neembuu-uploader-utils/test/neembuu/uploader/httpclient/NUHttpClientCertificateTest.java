package neembuu.uploader.httpclient;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.KeyStore;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLServerSocket;
import org.apache.http.HttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.conn.ssl.SSLSocketFactory;
import org.apache.http.impl.client.DefaultHttpClient;
import org.apache.http.util.EntityUtils;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * The HTTP client accepts only certificates it trusts, for the right host.
 * A local HTTPS server uses a self-signed certificate for "localhost"
 * (localhost.p12, password "changeit", valid until 2126). These tests don't
 * need the internet.
 */
public class NUHttpClientCertificateTest {

    private static final String PASSWORD = "changeit";
    private static File keyStore;
    private static SSLServerSocket server;

    @BeforeClass
    public static void startServer() throws Exception {
        keyStore = File.createTempFile("localhost", ".p12");
        try (InputStream in = NUHttpClientCertificateTest.class.getResourceAsStream("localhost.p12")) {
            assertNotNull("localhost.p12 is missing", in);
            Files.copy(in, keyStore.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(keyStore.toPath())) {
            ks.load(in, PASSWORD.toCharArray());
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, PASSWORD.toCharArray());
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), null, null);
        server = (SSLServerSocket) ctx.getServerSocketFactory().createServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));

        Thread accept = new Thread("HTTPS test server") {
            @Override public void run() {
                while (!server.isClosed()) {
                    try (Socket socket = server.accept()) {
                        BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), "US-ASCII"));
                        String line;
                        while ((line = in.readLine()) != null && !line.isEmpty()) {
                            // read the request headers
                        }
                        OutputStream out = socket.getOutputStream();
                        out.write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok".getBytes("US-ASCII"));
                        out.flush();
                    } catch (Exception refusedByTheClient) {
                    }
                }
            }
        };
        accept.setDaemon(true);
        accept.start();
    }

    @AfterClass
    public static void stopServer() throws Exception {
        server.close();
        Files.deleteIfExists(keyStore.toPath());
    }

    private static String get(String host, int port) throws Exception {
        DefaultHttpClient client = NUHttpClient.newHttpClient();
        try {
            HttpResponse response = client.execute(new HttpGet("https://" + host + ":" + port + "/"));
            return EntityUtils.toString(response.getEntity());
        } finally {
            client.getConnectionManager().shutdown();
        }
    }

    /**
     * Java reads the trust store once per process, so the cases that trust
     * the test certificate run in a new process started with it. Prints what
     * each host gave: the page or the exception's class.
     */
    public static class TrustingProcess {
        public static void main(String[] args) throws Exception {
            int port = Integer.parseInt(args[0]);
            for (String host : new String[]{"localhost", "127.0.0.1"}) {
                String result;
                try {
                    result = get(host, port);
                } catch (Exception e) {
                    result = e instanceof SSLException ? "SSLException" : e.toString();
                }
                System.out.println(host + "=" + result);
            }
        }
    }

    private static String runTrustingProcess() throws Exception {
        String java = System.getProperty("java.home") + File.separator + "bin" + File.separator + "java";
        Process process = new ProcessBuilder(java,
                "-Djavax.net.ssl.trustStore=" + keyStore.getAbsolutePath(),
                "-Djavax.net.ssl.trustStoreType=PKCS12",
                "-Djavax.net.ssl.trustStorePassword=" + PASSWORD,
                "-cp", System.getProperty("java.class.path"),
                TrustingProcess.class.getName(), String.valueOf(server.getLocalPort()))
                .redirectErrorStream(true).start();
        StringBuilder output = new StringBuilder();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(process.getInputStream(), "UTF-8"))) {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.startsWith("localhost=") || line.startsWith("127.0.0.1=")) output.append(line).append('\n');
            }
        }
        assertEquals(0, process.waitFor());
        return output.toString();
    }

    /** The certificate isn't signed by anyone the Java runtime trusts. */
    @Test(expected = SSLException.class)
    public void testUntrustedCertificateIsRefused() throws Exception {
        get("localhost", server.getLocalPort());
    }

    /**
     * Host names are checked as browsers do: a wildcard covers one level.
     */
    @Test
    public void testHostNamesAreCheckedStrictly() throws Exception {
        DefaultHttpClient client = NUHttpClient.newHttpClient();
        SSLSocketFactory https = (SSLSocketFactory) client.getConnectionManager()
                .getSchemeRegistry().getScheme("https").getSchemeSocketFactory();
        assertSame(SSLSocketFactory.STRICT_HOSTNAME_VERIFIER, https.getHostnameVerifier());
        client.getConnectionManager().shutdown();
    }

    /**
     * With the certificate trusted (as javax.net.ssl.trustStore), the same
     * server works under its own name, and is still refused under another.
     */
    @Test
    public void testTrustedCertificateOnlyForItsOwnName() throws Exception {
        assertEquals("localhost=ok\n127.0.0.1=SSLException\n", runTrustingProcess());
    }
}
