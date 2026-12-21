/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.accounts;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.accounts.NUInvalidLoginException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpPost;
import neembuu.uploader.interfaces.abstractimpl.AbstractAccount;
import neembuu.uploader.translation.Translation;
import neembuu.uploader.utils.NULogger;
import org.apache.http.HttpResponse;
import org.apache.http.NameValuePair;
import org.apache.http.client.HttpClient;
import org.apache.http.client.entity.UrlEncodedFormEntity;
import org.apache.http.message.BasicNameValuePair;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.util.EntityUtils;
import org.json.JSONObject;

/**
 * RapidGator.net account, logged in through the official API v2
 * ({@code user/login}, see https://rapidgator.net/article/api/user#login).
 * The user enters the e-mail address and the password of the account; the
 * API answers with an access token that the uploader passes to every
 * {@code file/upload} and {@code file/upload_info} call.
 * <p>
 * Accounts with two-factor authentication need a {@code code} parameter that
 * this login form cannot ask for: their login fails with the API's
 * {@code "Error: Invalid auth code"}.
 *
 * @author vigneshwaran
 * @author davidepastore
 */
public class RapidGatorAccount extends AbstractAccount {

    /** {@code user/login} endpoint of the RapidGator API v2. */
    public static final String LOGIN_URL = "https://rapidgator.net/api/v2/user/login";

    private final HttpClient httpclient = NUHttpClient.getHttpClient();

    /** Access token returned by {@code user/login}. */
    private volatile String token = "";

    /** {@code user.upload.max_file_size} of the account, or -1 if unknown. */
    private volatile long maxFileSize = -1;

    public RapidGatorAccount() {
        KEY_USERNAME = "rgusername";
        KEY_PASSWORD = "rgpassword";
        HOSTNAME = "RapidGator.net";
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
            NULogger.getLogger().info("** RapidGator.net ** => Trying to log in through the API");
            if (!requestToken()) {
                throw new NUInvalidLoginException(getUsername(), getHOSTNAME());
            }
            loginsuccessful = true;
            username = getUsername();
            password = getPassword();
            hostsAccountUI().hostUI(HOSTNAME).setEnabled(true);
            NULogger.getLogger().log(Level.INFO, "** RapidGator.net ** => Logged in successfully (premium: {0})", premium);
        } catch (NUException ex) {
            //If login failed, then showing error message and showing accounts manager again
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

    /**
     * Asks {@code user/login} for a new access token with the stored
     * credentials, without touching the UI. Used by {@link #login()} and by
     * the uploader when the API rejects an expired token.
     * @return true if a token was received, false if the API refused the
     * credentials (the reason is logged).
     * @throws Exception on network errors or an unreadable response.
     */
    public synchronized boolean requestToken() throws Exception {
        httpContext = new BasicHttpContext();
        NUHttpPost httpPost = new NUHttpPost(LOGIN_URL);
        List<NameValuePair> formparams = new ArrayList<NameValuePair>();
        formparams.add(new BasicNameValuePair("login", getUsername()));
        formparams.add(new BasicNameValuePair("password", getPassword()));
        httpPost.setEntity(new UrlEncodedFormEntity(formparams, "UTF-8"));

        HttpResponse httpResponse = httpclient.execute(httpPost, httpContext);
        String responseString = EntityUtils.toString(httpResponse.getEntity());

        String newToken = parseLoginToken(responseString);
        if (newToken == null) {
            NULogger.getLogger().log(Level.INFO, "** RapidGator.net ** => Login refused: {0}", parseErrorDetails(responseString));
            token = "";
            return false;
        }
        token = newToken;
        premium = parseIsPremium(responseString);
        maxFileSize = parseMaxFileSize(responseString);
        return true;
    }

    /**
     * @return the access token of the current session (empty if not logged in).
     */
    public String getToken() {
        return token;
    }

    /**
     * @return the maximum file size the API reported for this account
     * ({@code user.upload.max_file_size}), or -1 if it did not report one.
     */
    public long getMaxFileSize() {
        return maxFileSize;
    }

    private void resetLogin() {
        loginsuccessful = false;
        premium = false;
        token = "";
        maxFileSize = -1;
        username = "";
        password = "";
    }

    /**
     * Reads the access token from a {@code user/login} response.
     * @param response the response body.
     * @return the token, or {@code null} if the status is not 200 or the
     * token is missing or empty.
     */
    public static String parseLoginToken(String response) {
        JSONObject data = successResponse(response);
        if (data == null) {
            return null;
        }
        String value = data.optString("token", null);
        return (value == null || value.isEmpty()) ? null : value;
    }

    /**
     * Reads {@code user.is_premium} from a {@code user/login} or
     * {@code user/info} response.
     * @param response the response body.
     * @return true only if the API says the account is premium.
     */
    public static boolean parseIsPremium(String response) {
        JSONObject user = user(response);
        return user != null && user.optBoolean("is_premium", false);
    }

    /**
     * Reads {@code user.upload.max_file_size} from a {@code user/login} or
     * {@code user/info} response.
     * @param response the response body.
     * @return the size in bytes, or -1 if it is missing or not positive.
     */
    public static long parseMaxFileSize(String response) {
        JSONObject user = user(response);
        if (user == null) {
            return -1;
        }
        JSONObject upload = user.optJSONObject("upload");
        if (upload == null) {
            return -1;
        }
        long size = upload.optLong("max_file_size", -1);
        return size > 0 ? size : -1;
    }

    /**
     * Reads the error message ({@code details}) of an API response.
     * @param response the response body.
     * @return the {@code details} string, or a generic message (containing the
     * status code when there is one) if it is missing.
     */
    public static String parseErrorDetails(String response) {
        JSONObject json = parse(response);
        if (json == null) {
            return "Unreadable response";
        }
        String details = json.optString("details", null);
        if (details != null && !details.isEmpty()) {
            return details;
        }
        return "Error status " + json.optInt("status", -1);
    }

    private static JSONObject user(String response) {
        JSONObject data = successResponse(response);
        return data == null ? null : data.optJSONObject("user");
    }

    /**
     * @return the {@code response} object of a response with status 200, or
     * {@code null}.
     */
    private static JSONObject successResponse(String response) {
        JSONObject json = parse(response);
        if (json == null || json.optInt("status", -1) != 200) {
            return null;
        }
        return json.optJSONObject("response");
    }

    private static JSONObject parse(String response) {
        if (response == null) {
            return null;
        }
        try {
            return new JSONObject(response);
        } catch (Exception e) {
            return null;
        }
    }
}
