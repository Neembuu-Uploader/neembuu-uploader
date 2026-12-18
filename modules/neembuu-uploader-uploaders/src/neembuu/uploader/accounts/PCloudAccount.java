/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.accounts;

import java.io.UnsupportedEncodingException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.accounts.NUInvalidLoginException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpGet;
import neembuu.uploader.httpclient.httprequest.NUHttpPost;
import neembuu.uploader.interfaces.abstractimpl.AbstractAccount;
import neembuu.uploader.translation.Translation;
import neembuu.uploader.utils.NULogger;
import org.apache.http.HttpResponse;
import org.apache.http.NameValuePair;
import org.apache.http.client.HttpClient;
import org.apache.http.client.entity.UrlEncodedFormEntity;
import org.apache.http.message.BasicNameValuePair;
import org.apache.http.util.EntityUtils;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * pCloud account (e-mail address and password), using the HTTP JSON API
 * documented at https://docs.pcloud.com/.
 * <p>
 * pCloud keeps each user in one of two data regions and the API must be
 * called on that region's host: api.pcloud.com (United States) or
 * eapi.pcloud.com (Europe). The login is done with {@code userinfo?getauth=1}
 * and the digest method of https://docs.pcloud.com/methods/intro/authentication.html
 * ({@code getdigest}, then {@code passworddigest = sha1(password +
 * sha1(lowercase username) + digest)}), so the plain password is never sent.
 * The returned auth token is used by the uploader.
 *
 * @author Neembuu Uploader
 */
public class PCloudAccount extends AbstractAccount {

    public static final String US_API_HOST = "api.pcloud.com";
    public static final String EU_API_HOST = "eapi.pcloud.com";

    /** Wrong credentials. */
    public static final int RESULT_LOGIN_FAILED = 2000;
    /** The user is in another data region: the response names the right one. */
    public static final int RESULT_ANOTHER_LOCATION = 2321;

    private final HttpClient httpclient = NUHttpClient.getHttpClient();

    private String apiHost = US_API_HOST;
    private String authToken = "";
    private long quota = 0;
    private long usedQuota = 0;

    public PCloudAccount() {
        KEY_USERNAME = "pcloudusername";
        KEY_PASSWORD = "pcloudpassword";
        HOSTNAME = "pCloud.com";
    }

    /** @return the API host of the user's data region. */
    public String getApiHost() {
        return apiHost;
    }

    /** @return the auth token returned at login. */
    public String getAuthToken() {
        return authToken;
    }

    /**
     * @return the free space of the account in bytes, or -1 if unknown.
     */
    public long getFreeSpace() {
        if (quota <= 0) {
            return -1;
        }
        return Math.max(0, quota - usedQuota);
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
            String host = US_API_HOST;
            boolean triedOtherRegion = false;
            String responseString = null;
            //At most: first host, the host of the user's region, the other default host.
            for (int attempt = 0; attempt < 3; attempt++) {
                NULogger.getLogger().log(Level.INFO, "** pCloud.com ** => Logging in on {0} ...", host);
                responseString = userInfo(host);
                int result = parseResult(responseString);
                if (result == 0) {
                    break;
                }
                if (result == RESULT_ANOTHER_LOCATION) {
                    String next = parseLocationHost(responseString, host);
                    NULogger.getLogger().log(Level.INFO, "** pCloud.com ** => The account is on {0}", next);
                    host = next;
                    triedOtherRegion = true;
                } else if (result == RESULT_LOGIN_FAILED && !triedOtherRegion) {
                    //Try the other data region once before reporting wrong credentials.
                    host = otherRegionHost(host);
                    triedOtherRegion = true;
                } else if (result == RESULT_LOGIN_FAILED) {
                    throw new NUInvalidLoginException(getUsername(), HOSTNAME);
                } else {
                    throw new Exception("userinfo failed: " + parseError(responseString));
                }
            }
            if (parseResult(responseString) != 0) {
                throw new Exception("userinfo failed: " + parseError(responseString));
            }

            String token = parseAuth(responseString);
            if (token == null) {
                throw new Exception("userinfo did not return an auth token");
            }
            JSONObject info = new JSONObject(responseString);
            apiHost = host;
            authToken = token;
            premium = info.optBoolean("premium", false);
            quota = info.optLong("quota", 0);
            usedQuota = info.optLong("usedquota", 0);

            loginsuccessful = true;
            username = getUsername();
            password = getPassword();
            hostsAccountUI().hostUI(HOSTNAME).setEnabled(true);
            NULogger.getLogger().info("** pCloud.com ** => Logged in successfully!");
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

    /**
     * Get a digest from the host and call userinfo with the digest login.
     * @return the userinfo response body
     */
    private String userInfo(String host) throws Exception {
        NUHttpGet httpGet = new NUHttpGet("https://" + host + "/getdigest");
        HttpResponse httpResponse = httpclient.execute(httpGet);
        String digestResponse = EntityUtils.toString(httpResponse.getEntity());
        String digest = parseDigest(digestResponse);
        if (digest == null) {
            throw new Exception("getdigest failed: " + parseError(digestResponse));
        }

        NUHttpPost httpPost = new NUHttpPost("https://" + host + "/userinfo");
        List<NameValuePair> formparams = new ArrayList<NameValuePair>();
        formparams.add(new BasicNameValuePair("getauth", "1"));
        formparams.add(new BasicNameValuePair("logout", "1"));
        formparams.add(new BasicNameValuePair("username", getUsername()));
        formparams.add(new BasicNameValuePair("digest", digest));
        formparams.add(new BasicNameValuePair("passworddigest", passwordDigest(getPassword(), getUsername(), digest)));
        httpPost.setEntity(new UrlEncodedFormEntity(formparams, "UTF-8"));
        httpResponse = httpclient.execute(httpPost);
        return EntityUtils.toString(httpResponse.getEntity());
    }

    /**
     * Compute the password digest of the digest login:
     * sha1(password + sha1(lowercase username) + digest), lowercase hex.
     */
    public static String passwordDigest(String password, String username, String digest) {
        return sha1Hex(password + sha1Hex(username.toLowerCase(Locale.ENGLISH)) + digest);
    }

    /**
     * @param json a pCloud API response
     * @return its "result" code (0 is success), or -1 if it can not be read
     */
    public static int parseResult(String json) {
        try {
            return new JSONObject(json).optInt("result", -1);
        } catch (JSONException ex) {
            return -1;
        }
    }

    /**
     * Describe an error response ("result: error") for the log.
     */
    public static String parseError(String json) {
        try {
            JSONObject object = new JSONObject(json);
            return object.optInt("result", -1) + ": " + object.optString("error", "");
        } catch (JSONException ex) {
            return String.valueOf(json);
        }
    }

    /**
     * @param json a getdigest response
     * @return the digest, or null if the call failed
     */
    public static String parseDigest(String json) {
        return successfulString(json, "digest");
    }

    /**
     * @param json a userinfo?getauth=1 response
     * @return the auth token, or null if the login failed
     */
    public static String parseAuth(String json) {
        return successfulString(json, "auth");
    }

    /**
     * Read the API host of the user's data region from a 2321 ("another
     * location") response. The response is expected to carry a "location"
     * object; its "api" host is used if present, otherwise its "id"
     * (1 = United States, 2 = Europe, as in the OAuth locationid). When none
     * of them can be read, the other default host is returned.
     * @param json the userinfo response
     * @param currentHost the host that returned it
     * @return the host to log in on
     */
    public static String parseLocationHost(String json, String currentHost) {
        try {
            JSONObject location = new JSONObject(json).optJSONObject("location");
            if (location != null) {
                String api = location.optString("api", "")
                        .replaceFirst("^https?://", "").replaceFirst("/+$", "");
                if (!api.isEmpty()) {
                    return api;
                }
                int id = location.optInt("id", 0);
                if (id == 1) {
                    return US_API_HOST;
                }
                if (id == 2) {
                    return EU_API_HOST;
                }
            }
        } catch (JSONException ex) {
            //Use the other region below.
        }
        return otherRegionHost(currentHost);
    }

    /**
     * @return eapi.pcloud.com for api.pcloud.com and api.pcloud.com otherwise
     */
    public static String otherRegionHost(String host) {
        return US_API_HOST.equals(host) ? EU_API_HOST : US_API_HOST;
    }

    private static String successfulString(String json, String key) {
        try {
            JSONObject object = new JSONObject(json);
            if (object.optInt("result", -1) != 0) {
                return null;
            }
            String value = object.optString(key, "");
            return value.isEmpty() ? null : value;
        } catch (JSONException ex) {
            return null;
        }
    }

    private static String sha1Hex(String text) {
        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            byte[] hash = sha1.digest(text.getBytes("UTF-8"));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(String.format("%02x", b & 0xff));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        } catch (UnsupportedEncodingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private void resetLogin() {
        loginsuccessful = false;
        premium = false;
        apiHost = US_API_HOST;
        authToken = "";
        quota = 0;
        usedQuota = 0;
        username = "";
        password = "";
    }
}
