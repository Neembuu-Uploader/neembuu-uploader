/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.accounts;

import java.util.logging.Level;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.accounts.NUInvalidLoginException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpGet;
import neembuu.uploader.interfaces.abstractimpl.AbstractAccount;
import neembuu.uploader.translation.Translation;
import neembuu.uploader.utils.NULogger;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.util.EntityUtils;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Internet Archive (archive.org) account. Uploads use the IA-S3 API, which
 * authenticates with a pair of S3-like keys instead of the account password.
 * The keys are shown on https://archive.org/account/s3.php when logged in:
 * put the <b>access key</b> as username and the <b>secret key</b> as password.
 * The keys are checked with GET https://s3.us.archive.org/?check_auth=1.
 */
public class InternetArchiveAccount extends AbstractAccount {

    static final String CHECK_AUTH_URL = "https://s3.us.archive.org/?check_auth=1";

    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private HttpResponse httpResponse;
    private NUHttpGet httpGet;
    private String responseString;

    public InternetArchiveAccount() {
        KEY_USERNAME = "iaaccesskey";
        KEY_PASSWORD = "iasecretkey";
        HOSTNAME = "Archive.org";
    }

    /**
     * @return the IA-S3 access key of the logged in account
     */
    public String getAccessKey() {
        return username.trim();
    }

    /**
     * @return the IA-S3 secret key of the logged in account
     */
    public String getSecretKey() {
        return password.trim();
    }

    /**
     * Build the value of the IA-S3 "authorization" header
     * (https://archive.org/developers/ias3.html): {@code LOW accesskey:secret}.
     * @param accessKey the IA-S3 access key
     * @param secretKey the IA-S3 secret key
     * @return the header value
     */
    public static String authorizationHeader(String accessKey, String secretKey) {
        return "LOW " + accessKey.trim() + ":" + secretKey.trim();
    }

    /**
     * Read the answer of GET https://s3.us.archive.org/?check_auth=1, e.g.
     * {"error": "The AWS Access Key Id you provided does not exist in our records.",
     * "accesskey": "...", "authorized": false}.
     * @param response the body of the response
     * @return true only if the response says the keys are authorized
     */
    public static boolean isAuthorized(String response) {
        try {
            return new JSONObject(response).optBoolean("authorized", false);
        } catch (JSONException e) {
            return false;
        }
    }

    /**
     * Read the error message of a check_auth answer.
     * @param response the body of the response
     * @return the "error" field, or an empty string if there is none
     */
    public static String checkAuthError(String response) {
        try {
            return new JSONObject(response).optString("error", "");
        } catch (JSONException e) {
            return "";
        }
    }

    @Override
    public void disableLogin() {
        resetLogin();
        //These code are necessary for account only sites.
        hostsAccountUI().hostUI(HOSTNAME).setEnabled(false);
        hostsAccountUI().hostUI(HOSTNAME).setSelected(false);
        updateSelectedHostsLabel();
        NULogger.getLogger().log(Level.INFO, "{0} account disabled", getHOSTNAME());
    }

    @Override
    public void login() {
        loginsuccessful = false;
        try {
            httpContext = new BasicHttpContext();
            String accessKey = getUsername() == null ? "" : getUsername().trim();
            String secretKey = getPassword() == null ? "" : getPassword().trim();
            if (accessKey.isEmpty() || secretKey.isEmpty()) {
                throw new NUInvalidLoginException(getUsername(), HOSTNAME);
            }

            NULogger.getLogger().info("Checking the Archive.org IA-S3 keys");
            httpGet = new NUHttpGet(CHECK_AUTH_URL);
            httpGet.setHeader("authorization", authorizationHeader(accessKey, secretKey));
            httpResponse = httpclient.execute(httpGet, httpContext);
            NULogger.getLogger().info(httpResponse.getStatusLine().toString());
            responseString = EntityUtils.toString(httpResponse.getEntity());

            if (isAuthorized(responseString)) {
                loginsuccessful = true;
                username = getUsername();
                password = getPassword();
                hostsAccountUI().hostUI(HOSTNAME).setEnabled(true);
                NULogger.getLogger().info("Archive.org login successful!");
            } else if (responseString.contains("\"authorized\"")) {
                NULogger.getLogger().log(Level.INFO, "Archive.org keys rejected: {0}", checkAuthError(responseString));
                throw new NUInvalidLoginException(getUsername(), HOSTNAME);
            } else {
                throw new Exception("Login error: " + httpResponse.getStatusLine());
            }
        } catch (NUException ex) {
            resetLogin();
            ex.printError();
            accountUIShow().setVisible(true);
        } catch (Exception e) {
            resetLogin();
            NULogger.getLogger().log(Level.SEVERE, "{0}: {1}", new Object[]{getClass().getName(), e});
            showWarningMessage(Translation.T().loginerror(), HOSTNAME);
            accountUIShow().setVisible(true);
        }
    }

    private void resetLogin() {
        loginsuccessful = false;
        username = "";
        password = "";
    }
}
