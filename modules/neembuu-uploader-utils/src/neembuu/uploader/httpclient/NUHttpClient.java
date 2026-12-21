/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.httpclient;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.security.KeyManagementException;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.proxy.NUProxyException;
import neembuu.uploader.exceptions.proxy.NUProxyHostException;
import neembuu.uploader.exceptions.proxy.NUProxyPortException;
import neembuu.uploader.utils.IntegerUtils;
import neembuu.uploader.utils.NULogger;
import org.apache.http.Header;
import org.apache.http.HttpHost;
import org.apache.http.HttpRequest;
import org.apache.http.HttpResponse;
import org.apache.http.ProtocolException;
import org.apache.http.client.CookieStore;
import org.apache.http.client.HttpClient;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.params.ClientPNames;
import org.apache.http.client.params.CookiePolicy;
import org.apache.http.conn.ClientConnectionManager;
import org.apache.http.conn.params.ConnRoutePNames;
import org.apache.http.conn.scheme.PlainSocketFactory;
import org.apache.http.conn.scheme.Scheme;
import org.apache.http.conn.scheme.SchemeRegistry;
import org.apache.http.conn.ssl.SSLSocketFactory;
import org.apache.http.cookie.Cookie;
import org.apache.http.impl.client.BasicCookieStore;
import org.apache.http.impl.client.DefaultHttpClient;
import org.apache.http.impl.client.DefaultRedirectStrategy;
import org.apache.http.impl.conn.PoolingClientConnectionManager;
import org.apache.http.impl.cookie.BasicClientCookie;
import org.apache.http.params.HttpConnectionParams;
import org.apache.http.protocol.HttpContext;
import org.apache.http.util.EntityUtils;

/**
 * I'm working to use this everywhere (every connection).
 * This is a singleton class for the HttpClient.
 * With this you can handle proxy.
 * @author davidepastore
 */
public class NUHttpClient {

    /**
     * How long to wait for a connection to a server to open, in milliseconds.
     * Without it, a host that is down or blocked makes an upload hang until
     * the operating system gives up, which can take many minutes.
     * <p>
     * This covers opening the connection only: once it is open, the upload
     * can take as long as it needs. There is deliberately no socket (read)
     * timeout, because some hosts take minutes to answer after receiving a
     * large file.
     */
    public static final int CONNECT_TIMEOUT_MILLIS = 30 * 1000;

    /**
     * The page requested through a proxy to check that it works: the
     * project's own site, so the check tells no one else about the user.
     */
    public static final String PROXY_CHECK_URL = "https://neembuu-uploader.github.io/";

    /**
     * How long checking a proxy waits to connect, and then for an answer.
     */
    public static final int PROXY_CHECK_TIMEOUT_MILLIS = 10 * 1000;

    private static DefaultHttpClient httpClient = null;

    /**
     * The proxy every client goes through, or null to connect directly.
     */
    private static volatile HttpHost proxy = null;
    
    /* Not instantiable */
    private NUHttpClient() {}
    
    /**
     * Return the httpclient.
     * @return the httpclient
     */
    public static HttpClient getHttpClient(){
        synchronized(HttpClient.class){
            if (httpClient == null) {
                httpClient = newHttpClient();
            }
        }
        return httpClient;
    }
        
    public static DefaultHttpClient newHttpClient(){
        //SSL http://javaskeleton.blogspot.it/2010/07/avoiding-peer-not-authenticated-with.html
        DefaultHttpClient httpClient_loc = null;
        SSLContext ctx;
        try {
            ctx = SSLContext.getInstance("TLS");

        X509TrustManager tm = new X509TrustManager() {

            @Override
            public void checkClientTrusted(X509Certificate[] xcs, String string) throws CertificateException {
            }

            @Override
            public void checkServerTrusted(X509Certificate[] xcs, String string) throws CertificateException {
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
            return null;
            }
        };
        ctx.init(null, new TrustManager[]{tm}, null);
        SSLSocketFactory ssf = new SSLSocketFactory(ctx);
        //ssf.setHostnameVerifier(SSLSocketFactory.ALLOW_ALL_HOSTNAME_VERIFIER);

        //Register schemes
        SchemeRegistry schemeRegistry = new SchemeRegistry();
        schemeRegistry.register(new Scheme("http", 80, PlainSocketFactory.getSocketFactory()));
        schemeRegistry.register(new Scheme("https", 443, ssf));
        ClientConnectionManager cm = new PoolingClientConnectionManager(schemeRegistry); // http://hc.apache.org/httpcomponents-client-ga/tutorial/html/connmgmt.html#d5e639


        httpClient_loc = new DefaultHttpClient(cm);
        httpClient_loc.getParams()
            .setParameter(ClientPNames.COOKIE_POLICY, CookiePolicy.BEST_MATCH) //CookiePolicy
            .setParameter(ClientPNames.ALLOW_CIRCULAR_REDIRECTS, true); //Circular Redirect
        HttpConnectionParams.setConnectionTimeout(httpClient_loc.getParams(), CONNECT_TIMEOUT_MILLIS);
        httpClient_loc.getParams().setParameter(ConnRoutePNames.DEFAULT_PROXY, proxy);

        //Set redirect strategy
        httpClient_loc.setRedirectStrategy(new CustomRedirectStrategy());

        } catch (KeyManagementException ex) {
            Logger.getLogger(NUHttpClient.class.getName()).log(Level.SEVERE, null, ex);
        } catch (NoSuchAlgorithmException ex) {
            Logger.getLogger(NUHttpClient.class.getName()).log(Level.SEVERE, null, ex);
        }
        return httpClient_loc;
    }
    
    /**
     * Checks that a proxy works, then sends every connection through it: the
     * shared client's and those of every client created from now on.
     * This makes a request through the proxy, so don't call it on the Swing
     * thread.
     * @param hostname the hostname (IP or DNS name)
     * @param port the port number
     */
    public static void setProxy(String hostname, String port) throws NUProxyException, NUProxyPortException, NUProxyHostException{
        setProxy(hostname, port, null);
    }
    
    /**
     * Checks that a proxy works, then sends every connection through it: the
     * shared client's and those of every client created from now on.
     * This makes a request through the proxy, so don't call it on the Swing
     * thread.
     * @param hostname the hostname (IP or DNS name)
     * @param port the port number
     * @param scheme the name of the scheme. null indicates the default scheme
     */
    public static void setProxy(String hostname, String port, String scheme) throws NUProxyException, NUProxyPortException, NUProxyHostException{
        HttpHost newProxy = proxyHost(hostname, port, scheme);
        checkProxy(newProxy);
        applyProxy(newProxy);
    }
    
    /**
     * Sends every connection through a proxy without checking it first, for
     * a proxy the user saved earlier: if it has stopped working, uploads
     * fail instead of quietly going around it.
     * @param hostname the hostname (IP or DNS name)
     * @param port the port number
     */
    public static void useProxy(String hostname, String port) throws NUProxyPortException, NUProxyHostException{
        applyProxy(proxyHost(hostname, port, null));
    }
    
    /**
     * Connect directly, without a proxy.
     */
    public static void resetProxy(){
        applyProxy(null);
    }
    
    /**
     * The proxy connections go through, or null if they connect directly.
     */
    public static HttpHost getProxy(){
        return proxy;
    }
    
    private static void applyProxy(HttpHost newProxy){
        proxy = newProxy;
        getHttpClient().getParams().setParameter(ConnRoutePNames.DEFAULT_PROXY, newProxy);
    }
    
    private static HttpHost proxyHost(String hostname, String port, String scheme) throws NUProxyPortException, NUProxyHostException{
        String host = hostname == null ? "" : hostname.trim();
        checkProxyHost(host);
        
        String portNumber = port == null ? "" : port.trim();
        checkProxyPort(portNumber);
        
        return new HttpHost(host, Integer.parseInt(portNumber), scheme);
    }
    
    /**
     * Delete all the cookie given the domain domain.
     * @param domain the domain name.
     */
    public static void deleteCookies(String domain) {
        CookieStore cookieStore = httpClient.getCookieStore();
        CookieStore newCookieStore = new BasicCookieStore();
        List<Cookie> cookies = cookieStore.getCookies();
        for(int i = 0; i < cookies.size(); i++){
            if(!cookies.get(i).getDomain().contains(domain)){
                newCookieStore.addCookie(cookies.get(i));
            }
        }
        
        //Set the new cookie store
        httpClient.setCookieStore(newCookieStore);
    }
    
    
    /**
     * Checks a proxy by requesting {@link #PROXY_CHECK_URL} through it. It
     * works if the page arrives: an error page made by the proxy (for
     * example because it wants a password, which isn't supported) doesn't
     * count.
     */
    private static void checkProxy(HttpHost toCheck) throws NUProxyException{
        String port = String.valueOf(toCheck.getPort());
        DefaultHttpClient client = newHttpClient();
        client.getParams().setParameter(ConnRoutePNames.DEFAULT_PROXY, toCheck);
        HttpConnectionParams.setConnectionTimeout(client.getParams(), PROXY_CHECK_TIMEOUT_MILLIS);
        HttpConnectionParams.setSoTimeout(client.getParams(), PROXY_CHECK_TIMEOUT_MILLIS);
        try {
            Logger.getLogger(NUHttpClient.class.getName()).log(Level.INFO, "Checking the proxy {0}", toCheck);
            HttpResponse httpResponse = client.execute(new HttpGet(PROXY_CHECK_URL));
            int status = httpResponse.getStatusLine().getStatusCode();
            EntityUtils.consumeQuietly(httpResponse.getEntity());
            if (status >= 400) {
                Logger.getLogger(NUHttpClient.class.getName()).log(Level.WARNING, "The proxy {0} answered {1}", new Object[]{toCheck, httpResponse.getStatusLine()});
                throw new NUProxyException(NUException.INVALID_PROXY, toCheck.getHostName(), port);
            }
        } catch (InterruptedIOException ex) {
            Logger.getLogger(NUHttpClient.class.getName()).log(Level.WARNING, null, ex);
            throw new NUProxyException(NUException.PROXY_TIMEOUT, toCheck.getHostName(), port);
        } catch (IOException ex) {
            Logger.getLogger(NUHttpClient.class.getName()).log(Level.WARNING, null, ex);
            throw new NUProxyException(NUException.INVALID_PROXY, toCheck.getHostName(), port);
        } finally {
            client.getConnectionManager().shutdown();
        }
    }
    
    /**
     * Check the proxy host.
     * @param host the host.
     */
    private static void checkProxyHost(String host) throws NUProxyHostException{
        if("".equals(host)){
            throw new NUProxyHostException(host);
        }
    }
    
    /**
     * Check the proxy port.
     * @param host the port.
     */
    private static void checkProxyPort(String port) throws NUProxyPortException{
        if(!IntegerUtils.isInteger(port)){
            throw new NUProxyPortException(port);
        }
        int number = Integer.parseInt(port);
        if(number < 1 || number > 65535){
            throw new NUProxyPortException(port);
        }
    }
    
}
