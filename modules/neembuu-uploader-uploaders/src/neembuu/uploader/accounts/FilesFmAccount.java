/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.accounts;

import java.nio.charset.Charset;
import java.util.logging.Level;
import neembuu.uploader.translation.Translation;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.accounts.NUInvalidLoginException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpGet;
import neembuu.uploader.interfaces.abstractimpl.AbstractAccount;
import neembuu.uploader.utils.NULogger;
import org.apache.commons.codec.binary.Base64;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.util.EntityUtils;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Optional Files.fm account: username (or e-mail) and password. The API
 * accepts them with HTTP Basic authentication on every request; they are
 * checked with GET https://api.files.fm/api/authenticate_user.php.
 * Accounts with two-factor authentication need the login confirmed by
 * e-mail first.
 */
public class FilesFmAccount extends AbstractAccount{

    static final String LOGIN_URL = "https://api.files.fm/api/authenticate_user.php";

    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private HttpResponse httpResponse;
    private NUHttpGet httpGet;
    private String responseString;

    public FilesFmAccount() {
        KEY_USERNAME = "filesfmusername";
        KEY_PASSWORD = "filesfmpassword";
        HOSTNAME = "Files.fm";
    }

    /**
     * @return the Authorization header value for the logged in account
     */
    public String getAuthorization() {
        return basicAuthorization(username, password);
    }

    /**
     * @param user the username or e-mail
     * @param pass the password
     * @return the HTTP Basic Authorization header value
     */
    public static String basicAuthorization(String user, String pass) {
        byte[] credentials = (user + ":" + pass).getBytes(Charset.forName("UTF-8"));
        return "Basic " + Base64.encodeBase64String(credentials);
    }

    /**
     * Read the answer of authenticate_user.php, e.g. {"Success":true,...} or
     * {"Success":false,"Message":"Login failed!","SessionID":null}.
     * @param response the API response
     * @return true if the login was accepted
     */
    public static boolean isLoginAccepted(String response) {
        try {
            return new JSONObject(response).optBoolean("Success", false);
        } catch (JSONException e) {
            return false;
        }
    }

    /**
     * @param response the API response
     * @return true if the account waits for a two-factor confirmation
     */
    public static boolean needsTwoFactor(String response) {
        try {
            return new JSONObject(response).optString("Status").startsWith("two_factor");
        } catch (JSONException e) {
            return false;
        }
    }

    @Override
    public void disableLogin() {
        resetLogin();
        NULogger.getLogger().log(Level.INFO, "{0} account disabled", getHOSTNAME());
    }

    @Override
    public void login() {
        loginsuccessful = false;
        try {
            httpContext = new BasicHttpContext();
            if (getUsername() == null || getUsername().isEmpty()
                    || getPassword() == null || getPassword().isEmpty()) {
                throw new NUInvalidLoginException(getUsername(), HOSTNAME);
            }

            NULogger.getLogger().info("Trying to log in to Files.fm");
            httpGet = new NUHttpGet(LOGIN_URL);
            httpGet.setHeader("Authorization", basicAuthorization(getUsername(), getPassword()));
            httpResponse = httpclient.execute(httpGet, httpContext);
            NULogger.getLogger().info(httpResponse.getStatusLine().toString());
            responseString = EntityUtils.toString(httpResponse.getEntity());

            if (isLoginAccepted(responseString)) {
                loginsuccessful = true;
                username = getUsername();
                password = getPassword();
                NULogger.getLogger().info("Files.fm login successful!");
            } else if (needsTwoFactor(responseString)) {
                throw new Exception("Files.fm asks for a two-factor confirmation sent by e-mail: " + responseString);
            } else {
                throw new NUInvalidLoginException(getUsername(), HOSTNAME);
            }
        } catch(NUException ex){
            resetLogin();
            ex.printError();
            accountUIShow().setVisible(true);
        } catch (Exception e) {
            resetLogin();
            NULogger.getLogger().log(Level.SEVERE, "{0}: {1}", new Object[]{getClass().getName(), e});
            showWarningMessage( Translation.T().loginerror(), HOSTNAME);
            accountUIShow().setVisible(true);
        }
    }

    private void resetLogin(){
        loginsuccessful = false;
        username = "";
        password = "";
    }
}
