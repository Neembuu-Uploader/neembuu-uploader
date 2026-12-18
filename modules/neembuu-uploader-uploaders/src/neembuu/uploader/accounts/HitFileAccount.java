/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.accounts;

import java.util.logging.Level;
import neembuu.uploader.translation.Translation;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.accounts.NUInvalidLoginException;
import neembuu.uploader.exceptions.accounts.NUTooManyTries;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpPost;
import neembuu.uploader.interfaces.abstractimpl.AbstractAccount;
import neembuu.uploader.utils.NULogger;
import org.apache.http.HttpResponse;
import org.apache.http.client.CookieStore;
import org.apache.http.client.HttpClient;
import org.apache.http.client.protocol.ClientContext;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.impl.client.BasicCookieStore;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.protocol.HttpContext;
import org.apache.http.util.EntityUtils;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * HitFile account. The site is a single-page app that talks to a JSON API on
 * app.hitfile.net/api; the session is kept in cookies.
 * <p>
 * The login form only shows a captcha (Cloudflare Turnstile) after a failed
 * attempt or when the user turned on "Use captcha to protect my account".
 * Neembuu cannot show that captcha, so in that case the login fails with a
 * message and uploads go on as anonymous.
 * @author Paralytic
 * @author davidepastore
 */
public class HitFileAccount extends AbstractAccount{

    /** Base URL of the JSON API used by the site. */
    public static final String API_URL = "https://app.hitfile.net/api";

    /** What the answer of /auth/login means. */
    public enum LoginResult {
        OK, INVALID_LOGIN, CAPTCHA_REQUIRED, TOO_MANY_REQUESTS, ERROR
    }

    private final HttpClient httpclient = NUHttpClient.getHttpClient();

    public HitFileAccount() {
        KEY_USERNAME = "hitflusername";
        KEY_PASSWORD = "hitflpassword";
        HOSTNAME = "HitFile.net";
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
            CookieStore cookieStore = new BasicCookieStore();
            httpContext.setAttribute(ClientContext.COOKIE_STORE, cookieStore);

            NULogger.getLogger().info("Trying to log in to HitFile.net");
            NUHttpPost httpPost = new NUHttpPost(API_URL + "/auth/login");
            httpPost.setEntity(new StringEntity(buildLoginRequest(getUsername(), getPassword()).toString(), ContentType.APPLICATION_JSON));
            HttpResponse httpResponse = httpclient.execute(httpPost, httpContext);
            int status = httpResponse.getStatusLine().getStatusCode();
            String responseString = EntityUtils.toString(httpResponse.getEntity());
            NULogger.getLogger().info(httpResponse.getStatusLine().toString());

            switch (classifyLogin(status, responseString)) {
                case OK:
                    break;
                case INVALID_LOGIN:
                    throw new NUInvalidLoginException(getUsername(), getHOSTNAME());
                case TOO_MANY_REQUESTS:
                    throw new NUTooManyTries(getUsername(), getHOSTNAME());
                case CAPTCHA_REQUIRED:
                    resetLogin();
                    showWarningMessage("HitFile.net asks for a captcha that Neembuu Uploader cannot show. "
                            + "Log in once on hitfile.net in your browser (or turn off \"Use captcha to protect my account\" "
                            + "in your HitFile settings), then try again. Until then files are uploaded as anonymous.", HOSTNAME);
                    return;
                default:
                    throw new Exception("HitFile.net login error: " + status + " " + responseString);
            }

            String appId = fetchAppId(httpContext);
            if (appId.isEmpty()) {
                throw new Exception("HitFile.net login error: not logged in after login");
            }

            loginsuccessful = true;
            username = getUsername();
            password = getPassword();
            NULogger.getLogger().info("HitFile.net login successful!");
        } catch(NUException ex){
            resetLogin();
            ex.printError();
            accountUIShow().setVisible(true);
        } catch (Exception e) {
            resetLogin();
            NULogger.getLogger().log(Level.SEVERE, "HitFile.net login exception: {0}", e);
            showWarningMessage( Translation.T().loginerror(), HOSTNAME);
            accountUIShow().setVisible(true);
        }

    }

    /**
     * Ask the API the id that the upload form sends as user_id.
     * @param context the HttpContext with the session cookies.
     * @return the id, or an empty string when the session is not logged in.
     */
    public String fetchAppId(HttpContext context) throws Exception {
        NUHttpPost httpPost = new NUHttpPost(API_URL + "/user/app/id");
        HttpResponse httpResponse = httpclient.execute(httpPost, context);
        return parseAppId(EntityUtils.toString(httpResponse.getEntity()));
    }

    private void resetLogin(){
        loginsuccessful = false;
        username = "";
        password = "";
    }

    /**
     * Build the body of /auth/login, as the site's login form sends it
     * before any captcha is shown.
     * @param email the email.
     * @param pass the password.
     * @return the JSON body.
     */
    public static JSONObject buildLoginRequest(String email, String pass) throws JSONException {
        JSONObject request = new JSONObject();
        request.put("email", email);
        request.put("password", pass);
        request.put("captcha", true);
        request.put("captchaResponse", "");
        request.put("captchaIndex", 0);
        return request;
    }

    /**
     * Understand the answer of /auth/login. Errors look like
     * {"error_name":"password_incorrect","data":{"needCaptcha":true}}.
     * @param httpStatus the HTTP status code.
     * @param body the answer text.
     * @return what it means.
     */
    public static LoginResult classifyLogin(int httpStatus, String body) {
        if (httpStatus == 429) {
            return LoginResult.TOO_MANY_REQUESTS;
        }
        String errorName = "";
        JSONObject data = null;
        try {
            JSONObject answer = new JSONObject(body);
            errorName = answer.optString("error_name", "");
            data = answer.optJSONObject("data");
        } catch (JSONException ex) {
            if (httpStatus >= 200 && httpStatus < 300) {
                return LoginResult.OK;
            }
            return LoginResult.ERROR;
        }
        if (errorName.isEmpty()) {
            return httpStatus >= 200 && httpStatus < 300 ? LoginResult.OK : LoginResult.ERROR;
        }
        if ("invalid_captcha".equals(errorName)) {
            return LoginResult.CAPTCHA_REQUIRED;
        }
        if ("password_incorrect".equals(errorName)) {
            if (data != null && data.optBoolean("needCaptcha", false)) {
                return LoginResult.CAPTCHA_REQUIRED;
            }
            return LoginResult.INVALID_LOGIN;
        }
        if ("validation_failed".equals(errorName)) {
            return LoginResult.INVALID_LOGIN;
        }
        return LoginResult.ERROR;
    }

    /**
     * Read the answer of /user/app/id, e.g. {"appId":12345} or {"appId":null}.
     * @param body the answer text.
     * @return the id, or an empty string when it is null or missing.
     */
    public static String parseAppId(String body) throws JSONException {
        JSONObject answer = new JSONObject(body);
        if (!answer.has("appId") || answer.isNull("appId")) {
            return "";
        }
        return String.valueOf(answer.get("appId"));
    }

}
