/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.accounts;

import java.io.UnsupportedEncodingException;
import java.util.logging.Level;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.accounts.NUInvalidLoginException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpGet;
import neembuu.uploader.interfaces.abstractimpl.AbstractAccount;
import neembuu.uploader.translation.Translation;
import neembuu.uploader.utils.NULogger;
import org.apache.commons.codec.binary.Base64;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.util.EntityUtils;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Pixeldrain account. Pixeldrain does not accept anonymous uploads: every
 * upload needs an API key of the user's account
 * (https://pixeldrain.com/user/api_keys, with the "Files: write" permission;
 * "Account: read" lets the plugin read the plan's file size limit).
 * <p>
 * Enter the pixeldrain user name in the username field and the
 * <b>API key</b> in the password field. The key is sent as the password of
 * HTTP Basic authentication with an empty user name, as described in
 * https://pixeldrain.com/api (Authentication). The account password is never
 * used.
 *
 * @author Neembuu Uploader
 */
public class PixeldrainAccount extends AbstractAccount {

    public static final String API_URL = "https://pixeldrain.com/api";

    private final HttpClient httpclient = NUHttpClient.getHttpClient();

    /** The API key that was checked by {@link #login()}. */
    private String apiKey = "";

    /** The user name returned by GET /user, or the one typed by the user. */
    private String displayName = "";

    /** The plan's file size limit in bytes, or 0 if it is unknown. */
    private long fileSizeLimit = 0;

    public PixeldrainAccount() {
        KEY_USERNAME = "pdusername";
        KEY_PASSWORD = "pdapikey";
        HOSTNAME = "Pixeldrain.com";
    }

    /**
     * @return the value of the Authorization header for the stored API key.
     */
    public String getAuthorizationHeader() {
        return authorizationHeader(apiKey);
    }

    /**
     * @return the user name to show in the host column.
     */
    public String getDisplayName() {
        return displayName;
    }

    /**
     * @return the plan's file size limit in bytes, or 0 if it is unknown
     * (the key has no "Account: read" permission).
     */
    public long getFileSizeLimit() {
        return fileSizeLimit;
    }

    /**
     * Build the HTTP Basic Authorization header for an API key: the user
     * name is empty and the key is the password.
     * @param apiKey the API key
     * @return "Basic " followed by base64(":" + apiKey)
     */
    public static String authorizationHeader(String apiKey) {
        try {
            byte[] encoded = Base64.encodeBase64((":" + apiKey).getBytes("UTF-8"));
            return "Basic " + new String(encoded, "US-ASCII");
        } catch (UnsupportedEncodingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Override
    public void disableLogin() {
        resetLogin();
        //Account only site: disable the host when the account is disabled.
        hostsAccountUI().hostUI(HOSTNAME).setEnabled(false);
        hostsAccountUI().hostUI(HOSTNAME).setSelected(false);
        updateSelectedHostsLabel();
        NULogger.getLogger().log(Level.INFO, "{0} account disabled", getHOSTNAME());
    }

    @Override
    public void login() {
        loginsuccessful = false;
        try {
            String key = getPassword().trim();
            NULogger.getLogger().info("** Pixeldrain.com ** => Checking the API key ...");

            NUHttpGet httpGet = new NUHttpGet(API_URL + "/user");
            httpGet.setHeader("Authorization", authorizationHeader(key));
            HttpResponse httpResponse = httpclient.execute(httpGet);
            int statusCode = httpResponse.getStatusLine().getStatusCode();
            String responseString = EntityUtils.toString(httpResponse.getEntity());
            NULogger.getLogger().info(httpResponse.getStatusLine().toString());

            String name = getUsername();
            long limit = 0;
            if (statusCode == 200) {
                JSONObject user = new JSONObject(responseString);
                if (!user.optBoolean("can_upload", true)) {
                    throw new Exception("The account can not upload yet, verify its e-mail address on pixeldrain.com");
                }
                String apiName = user.optString("username", "");
                if (!apiName.isEmpty()) {
                    name = apiName;
                }
                limit = parseFileSizeLimit(responseString);
            } else if (KEY_PERMISSION_DENIED.equals(parseErrorValue(responseString))) {
                //The key is valid but can not read the account: uploads can still work.
                NULogger.getLogger().info("** Pixeldrain.com ** => The API key has no account read permission, the file size limit is unknown.");
            } else if (statusCode == 401) {
                throw new NUInvalidLoginException(getUsername(), HOSTNAME);
            } else {
                throw new Exception("GET /user failed with HTTP " + statusCode + ": " + parseErrorMessage(responseString));
            }

            apiKey = key;
            displayName = name;
            fileSizeLimit = limit;
            loginsuccessful = true;
            username = getUsername();
            password = getPassword();
            hostsAccountUI().hostUI(HOSTNAME).setEnabled(true);
            NULogger.getLogger().info("** Pixeldrain.com ** => API key accepted.");
        } catch (NUException ex) {
            resetLogin();
            ex.printError();
            accountUIShow().setVisible(true);
        } catch (Exception e) {
            resetLogin();
            NULogger.getLogger().log(Level.SEVERE, "{0}: {1}", new Object[]{getClass().getName(), e});
            showWarningMessage(Translation.T().loginerror()
                    + " (Pixeldrain: enter an API key from pixeldrain.com/user/api_keys as the password)", HOSTNAME);
            accountUIShow().setVisible(true);
        }
    }

    /** Error value of a key that lacks the permission an endpoint needs. */
    public static final String KEY_PERMISSION_DENIED = "key_permission_denied";

    /**
     * Read subscription.file_size_limit from a GET /user response.
     * @param userJson the response body
     * @return the limit in bytes, or 0 if it is missing or not positive
     */
    public static long parseFileSizeLimit(String userJson) {
        try {
            JSONObject subscription = new JSONObject(userJson).optJSONObject("subscription");
            if (subscription == null) {
                return 0;
            }
            long limit = subscription.optLong("file_size_limit", 0);
            return limit > 0 ? limit : 0;
        } catch (JSONException ex) {
            return 0;
        }
    }

    /**
     * Read the machine-readable error code ("value") of an error response.
     * @param json the response body
     * @return the value, or null if the body is not an error object
     */
    public static String parseErrorValue(String json) {
        try {
            JSONObject object = new JSONObject(json);
            if (object.optBoolean("success", false) || !object.has("value")) {
                return null;
            }
            return object.getString("value");
        } catch (JSONException ex) {
            return null;
        }
    }

    /**
     * Describe an error response for the log.
     * @param json the response body
     * @return "value: message", or the raw body if it is not an error object
     */
    public static String parseErrorMessage(String json) {
        String value = parseErrorValue(json);
        if (value == null) {
            return json;
        }
        try {
            return value + ": " + new JSONObject(json).optString("message", "");
        } catch (JSONException ex) {
            return value;
        }
    }

    private void resetLogin() {
        loginsuccessful = false;
        apiKey = "";
        displayName = "";
        fileSizeLimit = 0;
        username = "";
        password = "";
    }
}
