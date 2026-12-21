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
 * Optional Krakenfiles.com account. The Krakenfiles API has no
 * username/password login: the account is identified by its private API
 * token (generated in the account settings). Put any name (e.g. the account
 * e-mail) as username and the API token as password. The token is checked
 * by listing one file of the account (GET https://krakenfiles.com/api/file),
 * which changes nothing.
 */
public class KrakenfilesAccount extends AbstractAccount{

    static final String CHECK_URL = "https://krakenfiles.com/api/file?perPage=1";

    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private HttpResponse httpResponse;
    private NUHttpGet httpGet;
    private String responseString;

    public KrakenfilesAccount() {
        KEY_USERNAME = "krakenfilesusername";
        KEY_PASSWORD = "krakenfilestoken";
        HOSTNAME = "Krakenfiles.com";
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
     * Check the answer of GET /api/file: the documented answer for an
     * accepted token is {"status":200,"perPage":1,...,"data":[...]}; a
     * rejected token gets HTTP 401 and {"message":"Invalid credentials."}.
     * @param response the API response
     * @return true if the token was accepted
     */
    public static boolean isTokenAccepted(String response) {
        try {
            JSONObject json = new JSONObject(response);
            return json.optInt("status") == 200 && json.optJSONArray("data") != null;
        } catch (JSONException e) {
            return false;
        } catch (NullPointerException e) {
            return false;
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

            NULogger.getLogger().info("Checking the Krakenfiles.com API token");
            httpGet = new NUHttpGet(CHECK_URL);
            httpGet.setHeader("Accept", "application/json");
            httpGet.setHeader("X-AUTH-TOKEN", token);
            httpResponse = httpclient.execute(httpGet, httpContext);
            NULogger.getLogger().info(httpResponse.getStatusLine().toString());
            responseString = EntityUtils.toString(httpResponse.getEntity());

            if (isTokenAccepted(responseString)) {
                loginsuccessful = true;
                username = getUsername();
                password = getPassword();
                NULogger.getLogger().info("Krakenfiles.com login successful!");
            } else if (httpResponse.getStatusLine().getStatusCode() == 401) {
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
