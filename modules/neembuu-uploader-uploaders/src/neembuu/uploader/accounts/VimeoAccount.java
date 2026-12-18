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
 * Vimeo account. The Vimeo API has no username/password login: uploads are
 * authorized by an access token. Create an app on
 * https://developer.vimeo.com/apps, then generate an "Authenticated (you)"
 * personal access token with the <b>upload</b> scope (plus public, private
 * and edit). Put any name (e.g. the Vimeo user name) as username and the
 * access token as password. The token is checked with
 * GET https://api.vimeo.com/oauth/verify, which also returns its scopes.
 */
public class VimeoAccount extends AbstractAccount {

    public static final String API_URL = "https://api.vimeo.com";
    public static final String ACCEPT = "application/vnd.vimeo.*+json;version=3.4";

    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private HttpResponse httpResponse;
    private NUHttpGet httpGet;
    private String responseString;

    public VimeoAccount() {
        KEY_USERNAME = "vimeousername";
        KEY_PASSWORD = "vimeotoken";
        HOSTNAME = "Vimeo.com";
    }

    /**
     * @return the access token of the logged in account
     */
    public String getToken() {
        return password.trim();
    }

    /**
     * @param token the access token
     * @return the value of the Authorization header
     */
    public static String authorizationHeader(String token) {
        return "bearer " + token.trim();
    }

    /**
     * Read the scopes of a token from the answer of GET /oauth/verify, e.g.
     * {"access_token":"...","token_type":"bearer","scope":"public private edit upload",...}.
     * @param response the body of the response
     * @return true if the token is valid and has the upload scope
     */
    public static boolean hasUploadScope(String response) {
        try {
            String scope = new JSONObject(response).optString("scope", "");
            for (String s : scope.trim().split("\\s+")) {
                if ("upload".equals(s)) {
                    return true;
                }
            }
            return false;
        } catch (JSONException e) {
            return false;
        }
    }

    /**
     * Read the name of the token owner from the answer of GET /oauth/verify.
     * @param response the body of the response
     * @return the user's name, or null if there is none
     */
    public static String parseUserName(String response) {
        try {
            JSONObject user = new JSONObject(response).optJSONObject("user");
            String name = user == null ? "" : user.optString("name", "");
            return name.isEmpty() ? null : name;
        } catch (JSONException e) {
            return null;
        }
    }

    /**
     * Read the message of a Vimeo API error, e.g.
     * {"error":"...","link":null,"developer_message":"...","error_code":8003}.
     * @param response the body of the response
     * @return the developer message (or the user message) followed by the
     * error code, or null if the body is not a Vimeo error
     */
    public static String parseError(String response) {
        try {
            JSONObject json = new JSONObject(response);
            String message = json.optString("developer_message", "");
            if (message.isEmpty()) {
                message = json.optString("error", "");
            }
            if (message.isEmpty() && !json.has("error_code")) {
                return null;
            }
            if (json.has("error_code")) {
                message = message + " (error code " + json.opt("error_code") + ")";
            }
            return message.trim();
        } catch (JSONException e) {
            return null;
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
            String token = getPassword() == null ? "" : getPassword().trim();
            if (token.isEmpty()) {
                throw new NUInvalidLoginException(getUsername(), HOSTNAME);
            }

            NULogger.getLogger().info("Checking the Vimeo access token");
            httpGet = new NUHttpGet(API_URL + "/oauth/verify");
            httpGet.setHeader("Authorization", authorizationHeader(token));
            httpGet.setHeader("Accept", ACCEPT);
            httpResponse = httpclient.execute(httpGet, httpContext);
            NULogger.getLogger().info(httpResponse.getStatusLine().toString());
            responseString = EntityUtils.toString(httpResponse.getEntity());
            int status = httpResponse.getStatusLine().getStatusCode();

            if (status == 401) {
                NULogger.getLogger().log(Level.INFO, "Vimeo token rejected: {0}", parseError(responseString));
                throw new NUInvalidLoginException(getUsername(), HOSTNAME);
            }
            if (status != 200) {
                throw new Exception("Login error: " + httpResponse.getStatusLine() + " " + parseError(responseString));
            }
            if (!hasUploadScope(responseString)) {
                throw new Exception("The Vimeo access token has no upload scope: generate a token with the upload scope");
            }

            loginsuccessful = true;
            username = getUsername();
            password = getPassword();
            hostsAccountUI().hostUI(HOSTNAME).setEnabled(true);
            NULogger.getLogger().log(Level.INFO, "Vimeo login successful ({0})", parseUserName(responseString));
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
