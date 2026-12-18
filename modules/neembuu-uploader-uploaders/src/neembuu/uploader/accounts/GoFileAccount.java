/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.accounts;

import java.util.logging.Level;
import neembuu.uploader.translation.Translation;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.accounts.NUInvalidLoginException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpGet;
import neembuu.uploader.interfaces.abstractimpl.AbstractAccount;
import neembuu.uploader.utils.NULogger;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.util.EntityUtils;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Optional GoFile.io account. Gofile has no username/password login: the
 * account is identified by its API token (shown on https://gofile.io/myprofile).
 * Put any name (e.g. the account e-mail) as username and the API token as
 * password. The token is checked with GET https://api.gofile.io/accounts/getid.
 */
public class GoFileAccount extends AbstractAccount{

    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private HttpResponse httpResponse;
    private NUHttpGet httpGet;
    private String responseString;

    public GoFileAccount() {
        KEY_USERNAME = "gofileusername";
        KEY_PASSWORD = "gofiletoken";
        HOSTNAME = "GoFile.io";
    }

    /**
     * @return the API token of the logged in account
     */
    public String getToken() {
        return password.trim();
    }

    @Override
    public void disableLogin() {
        resetLogin();
        NULogger.getLogger().log(Level.INFO, "{0} account disabled", getHOSTNAME());
    }

    /**
     * Read the account id from the response of /accounts/getid, e.g.
     * {"status":"ok","data":{"id":"8b9c...","email":"...","tier":"standard"}}.
     * @param response the API response
     * @return the account id, or null if the token was rejected
     * ({"status":"error-token","data":{}}) or the response is not valid
     */
    public static String parseAccountId(String response) {
        try {
            JSONObject json = new JSONObject(response);
            if (!"ok".equals(json.optString("status"))) {
                return null;
            }
            JSONObject data = json.optJSONObject("data");
            String id = data == null ? "" : data.optString("id");
            return id.isEmpty() ? null : id;
        } catch (JSONException e) {
            return null;
        }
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

            NULogger.getLogger().info("Checking the GoFile.io API token");
            httpGet = new NUHttpGet("https://api.gofile.io/accounts/getid");
            httpGet.setHeader("Authorization", "Bearer " + token);
            httpResponse = httpclient.execute(httpGet, httpContext);
            NULogger.getLogger().info(httpResponse.getStatusLine().toString());
            responseString = EntityUtils.toString(httpResponse.getEntity());

            String accountId = parseAccountId(responseString);
            if (accountId != null) {
                loginsuccessful = true;
                username = getUsername();
                password = getPassword();
                NULogger.getLogger().info("GoFile.io login successful!");
            } else if (responseString.contains("error-token")) {
                throw new NUInvalidLoginException(getUsername(), HOSTNAME);
            } else {
                throw new Exception("Login error: " + responseString);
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
