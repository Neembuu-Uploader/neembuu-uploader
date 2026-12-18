/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.accounts;

import java.awt.Desktop;
import java.net.URI;
import java.util.logging.Level;
import javax.swing.JOptionPane;
import neembuu.uploader.translation.Translation;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.accounts.NUBannedUserException;
import neembuu.uploader.exceptions.accounts.NUInvalidLoginException;
import neembuu.uploader.exceptions.accounts.NUTooManyTries;
import neembuu.uploader.exceptions.captcha.NUCaptchaException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpPost;
import neembuu.uploader.interfaces.abstractimpl.AbstractAccount;
import neembuu.uploader.utils.NULogger;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.util.EntityUtils;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Keep2Share account, logged in through the official JSON API
 * (<a href="https://keep2share.github.io/api/">docs</a>).
 * <p>
 * The API answers a login with an auth_token. When Keep2Share wants a
 * reCAPTCHA (errorCode 33), the user solves it in the browser on the page that
 * requestReCaptcha gives, and pastes the response code back. The token is
 * kept (encrypted) so that the captcha is not needed at every start.
 * @author davidepastore
 */
public class KeepTwoShareAccount extends AbstractAccount{

    /** Base URL of the Keep2Share API v2. */
    public static final String API_URL = "https://keep2share.cc/api/v2/";

    /** What a failed API login means for the user. */
    public enum LoginError {
        CAPTCHA_REQUIRED, INVALID_CAPTCHA, INVALID_LOGIN, BANNED, TOO_MANY_TRIES, OTHER
    }

    private static final String KEY_AUTH_TOKEN = "kptsauthtoken";
    private static final String KEY_AUTH_TOKEN_USER = "kptsauthtokenuser";

    private final HttpClient httpclient = NUHttpClient.getHttpClient();

    /** The auth_token of the logged-in user, empty when not logged in. */
    private String authToken = "";

    public KeepTwoShareAccount() {
        KEY_USERNAME = "kptsusername";
        KEY_PASSWORD = "kptspassword";
        HOSTNAME = "Keep2Share.cc";
    }

    /**
     * @return the auth_token to send with API calls (empty if not logged in).
     */
    public String getAuthToken() {
        return authToken;
    }

    @Override
    public void disableLogin() {
        resetLogin();
        forgetStoredToken();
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

            String token = storedTokenIfStillValid();
            if (token == null) {
                NULogger.getLogger().info("Trying to log in to Keep2Share.cc");
                token = loginWithPassword();
                storeToken(token);
            } else {
                NULogger.getLogger().info("Keep2Share.cc: reusing the saved auth token");
            }

            authToken = token;
            loginsuccessful = true;
            username = getUsername();
            password = getPassword();
            hostsAccountUI().hostUI(HOSTNAME).setEnabled(true);
            NULogger.getLogger().info("Keep2Share.cc login successful!");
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

    /**
     * Log in with username and password, solving a reCAPTCHA if asked.
     * @return the new auth_token.
     */
    private String loginWithPassword() throws Exception {
        JSONObject answer = postJson("login", buildLoginRequest(getUsername(), getPassword(), null, null));
        if (!isSuccess(answer) && classifyLoginError(getErrorCode(answer)) == LoginError.CAPTCHA_REQUIRED) {
            NULogger.getLogger().info("Keep2Share.cc asks for a reCAPTCHA");
            String[] challenge = parseCaptchaChallenge(postJson("requestReCaptcha", new JSONObject()));
            String response = askReCaptchaResponse(challenge[1]);
            if (response == null || response.trim().isEmpty()) {
                throw new NUCaptchaException(getHOSTNAME());
            }
            answer = postJson("login", buildLoginRequest(getUsername(), getPassword(), challenge[0], response.trim()));
        }

        if (isSuccess(answer)) {
            return parseAuthToken(answer);
        }

        int errorCode = getErrorCode(answer);
        switch (classifyLoginError(errorCode)) {
            case INVALID_LOGIN:
                throw new NUInvalidLoginException(getUsername(), getHOSTNAME());
            case BANNED:
                throw new NUBannedUserException(getUsername(), getHOSTNAME());
            case TOO_MANY_TRIES:
                throw new NUTooManyTries(getUsername(), getHOSTNAME());
            case CAPTCHA_REQUIRED:
            case INVALID_CAPTCHA:
                throw new NUCaptchaException(getHOSTNAME());
            default:
                throw new Exception("Keep2Share.cc login error " + errorCode + ": " + answer.optString("message"));
        }
    }

    /**
     * Open the reCAPTCHA page in the browser and ask the user for the code it shows.
     * @param captchaUrl the captcha_url given by requestReCaptcha.
     * @return what the user pasted, or null if cancelled.
     */
    private String askReCaptchaResponse(String captchaUrl) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(captchaUrl));
            }
        } catch (Exception ex) {
            NULogger.getLogger().log(Level.WARNING, "Cannot open the browser: {0}", ex.toString());
        }
        return JOptionPane.showInputDialog(null,
                "Keep2Share.cc asks you to solve a reCAPTCHA.\n"
                + "Open this page (it should already be open in your browser):\n"
                + captchaUrl + "\n"
                + "solve the captcha, then copy the code shown under \"Response:\" and paste it here.",
                Translation.T().captchacontrol() + " (" + getHOSTNAME() + ")",
                JOptionPane.QUESTION_MESSAGE);
    }

    /**
     * @return the saved token if it belongs to this user and the API still accepts it, null otherwise.
     */
    private String storedTokenIfStillValid() {
        try {
            String token = properties().getEncryptedProperty(KEY_AUTH_TOKEN);
            String tokenUser = properties().getProperty(KEY_AUTH_TOKEN_USER);
            if (token == null || token.isEmpty() || tokenUser == null || !tokenUser.equals(getUsername())) {
                return null;
            }
            JSONObject answer = postJson("accountInfo", buildTokenRequest(token));
            if (isSuccess(answer)) {
                return token;
            }
            NULogger.getLogger().log(Level.INFO, "Keep2Share.cc saved token refused: {0}", answer.optString("message"));
        } catch (Exception ex) {
            NULogger.getLogger().log(Level.INFO, "Keep2Share.cc saved token not usable: {0}", ex.toString());
        }
        forgetStoredToken();
        return null;
    }

    private void storeToken(String token) {
        properties().setEncryptedProperty(KEY_AUTH_TOKEN, token);
        properties().setProperty(KEY_AUTH_TOKEN_USER, getUsername());
    }

    private void forgetStoredToken() {
        properties().setEncryptedProperty(KEY_AUTH_TOKEN, "");
        properties().setProperty(KEY_AUTH_TOKEN_USER, "");
    }

    private JSONObject postJson(String method, JSONObject request) throws Exception {
        NUHttpPost httpPost = new NUHttpPost(API_URL + method);
        httpPost.setEntity(new StringEntity(request.toString(), ContentType.APPLICATION_JSON));
        HttpResponse httpResponse = httpclient.execute(httpPost, httpContext);
        String body = EntityUtils.toString(httpResponse.getEntity());
        NULogger.getLogger().log(Level.INFO, "Keep2Share.cc {0}: {1}", new Object[]{method, httpResponse.getStatusLine()});
        return parseResponse(body);
    }

    private void resetLogin(){
        loginsuccessful = false;
        authToken = "";
        username = "";
        password = "";
    }

    /**
     * Build the body of the login call.
     * @param user the username (email).
     * @param pass the password.
     * @param reCaptchaChallenge the challenge from requestReCaptcha, or null.
     * @param reCaptchaResponse the code the user got by solving it, or null.
     * @return the JSON body.
     */
    public static JSONObject buildLoginRequest(String user, String pass, String reCaptchaChallenge, String reCaptchaResponse) throws JSONException {
        JSONObject request = new JSONObject();
        request.put("username", user);
        request.put("password", pass);
        if (reCaptchaChallenge != null && reCaptchaResponse != null) {
            request.put("re_captcha_challenge", reCaptchaChallenge);
            request.put("re_captcha_response", reCaptchaResponse);
        }
        return request;
    }

    /**
     * Build the body of an API call that only needs the auth_token.
     * @param token the auth_token.
     * @return the JSON body.
     */
    public static JSONObject buildTokenRequest(String token) throws JSONException {
        JSONObject request = new JSONObject();
        request.put("auth_token", token);
        return request;
    }

    /**
     * Parse an API answer.
     * @param body the answer text.
     * @return the JSON object.
     * @throws JSONException if it is not JSON.
     */
    public static JSONObject parseResponse(String body) throws JSONException {
        return new JSONObject(body);
    }

    /**
     * @param answer an API answer.
     * @return true if its status is "success".
     */
    public static boolean isSuccess(JSONObject answer) {
        return "success".equals(answer.optString("status"));
    }

    /**
     * @param answer an API answer.
     * @return its errorCode, or -1 if there is none.
     */
    public static int getErrorCode(JSONObject answer) {
        return answer.optInt("errorCode", -1);
    }

    /**
     * Read the auth_token of a successful login.
     * @param answer the login answer.
     * @return the auth_token.
     * @throws Exception if the login failed or the token is missing.
     */
    public static String parseAuthToken(JSONObject answer) throws Exception {
        String token = answer.optString("auth_token", "");
        if (!isSuccess(answer) || token.isEmpty()) {
            throw new Exception("Keep2Share.cc: no auth_token in " + answer);
        }
        return token;
    }

    /**
     * Read the answer of requestReCaptcha.
     * @param answer the answer.
     * @return {challenge, captcha_url}.
     * @throws Exception if the call failed.
     */
    public static String[] parseCaptchaChallenge(JSONObject answer) throws Exception {
        String challenge = answer.optString("challenge", "");
        String captchaUrl = answer.optString("captcha_url", "");
        if (!isSuccess(answer) || challenge.isEmpty() || captchaUrl.isEmpty()) {
            throw new Exception("Keep2Share.cc: no captcha challenge in " + answer);
        }
        return new String[]{challenge, captchaUrl};
    }

    /**
     * Map the errorCode of a failed login to what it means for the user.
     * Codes from the API docs and JDownloader's K2SApi plugin.
     * @param errorCode the errorCode.
     * @return the kind of error.
     */
    public static LoginError classifyLoginError(int errorCode) {
        switch (errorCode) {
            case 30: // captcha required
            case 33: // reCAPTCHA required
                return LoginError.CAPTCHA_REQUIRED;
            case 31: // invalid captcha
                return LoginError.INVALID_CAPTCHA;
            case 70: // incorrect username or password
                return LoginError.INVALID_LOGIN;
            case 72: // account banned
            case 76: // account stolen
                return LoginError.BANNED;
            case 71: // login attempts exceeded
                return LoginError.TOO_MANY_TRIES;
            default:
                return LoginError.OTHER;
        }
    }

}
