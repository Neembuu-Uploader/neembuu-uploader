/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.accounts;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import neembuu.uploader.translation.Translation;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.accounts.NUInvalidLoginException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.httpclient.httprequest.NUHttpPost;
import neembuu.uploader.interfaces.abstractimpl.AbstractAccount;
import neembuu.uploader.utils.NUHttpClientUtils;
import neembuu.uploader.utils.NULogger;
import org.apache.http.HttpResponse;
import org.apache.http.NameValuePair;
import org.apache.http.client.CookieStore;
import org.apache.http.client.HttpClient;
import org.apache.http.client.entity.UrlEncodedFormEntity;
import org.apache.http.client.protocol.ClientContext;
import org.apache.http.impl.client.BasicCookieStore;
import org.apache.http.message.BasicNameValuePair;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.util.EntityUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/**
 * Logs in to eDisk.cz with the login form of https://www.edisk.cz/account/login/
 * (email, password and the form's hidden fields, form_id=Form_Login).
 *
 * @author Paralytic
 */
public class EdiskCzAccount extends AbstractAccount{

    static final String LOGIN_URL = "https://www.edisk.cz/account/login/";
    static final String HOMEPAGE = "https://www.edisk.cz/";

    private final HttpClient httpclient = NUHttpClient.getHttpClient();
    private HttpResponse httpResponse;
    private NUHttpPost httpPost;
    private CookieStore cookieStore;
    private String responseString;

    public EdiskCzAccount() {
        KEY_USERNAME = "ediskusername";
        KEY_PASSWORD = "ediskpassword";
        HOSTNAME = "EDisk.cz";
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
            initialize();

            Element form = findLoginForm(Jsoup.parse(responseString));
            if (form == null) {
                throw new Exception("Login form not found on " + LOGIN_URL);
            }

            NULogger.getLogger().info("Trying to log in to EDisk.cz");
            httpPost = new NUHttpPost(LOGIN_URL);
            httpPost.setHeader("Referer", LOGIN_URL);
            httpPost.setEntity(new UrlEncodedFormEntity(buildLoginParams(form, getUsername(), getPassword()), "UTF-8"));
            httpResponse = httpclient.execute(httpPost, httpContext);
            NULogger.getLogger().info(httpResponse.getStatusLine().toString());
            String loginResponse = EntityUtils.toString(httpResponse.getEntity());

            // The POST is not redirected automatically: check the homepage
            responseString = NUHttpClientUtils.getData(HOMEPAGE, httpContext);

            if (isLoggedIn(Jsoup.parse(responseString))) {
                loginsuccessful = true;
                username = getUsername();
                password = getPassword();
                NULogger.getLogger().info("EDisk.cz login successful!");

            } else {
                String error = findLoginError(Jsoup.parse(loginResponse));
                if (loginResponse.toLowerCase().contains("captcha")) {
                    throw new Exception("Login error: captcha required " + error);
                }
                if (findLoginForm(Jsoup.parse(loginResponse)) != null) {
                    // The login page came back: wrong email or password
                    NULogger.getLogger().log(Level.INFO, "EDisk.cz login error: {0}", error);
                    throw new NUInvalidLoginException(getUsername(), HOSTNAME);
                }

                //Generic exception
                throw new Exception("Login error: " + error);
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

    private void initialize() throws Exception {
        httpContext = new BasicHttpContext();
        cookieStore = new BasicCookieStore();
        httpContext.setAttribute(ClientContext.COOKIE_STORE, cookieStore);

        NULogger.getLogger().info("Getting startup cookies & login form from EDisk.cz");
        responseString = NUHttpClientUtils.getData(LOGIN_URL, httpContext);
    }

    /**
     * Find the login form (id Form_Login_form).
     * @param doc a page of the site
     * @return the login form, or null if the page has none
     */
    public static Element findLoginForm(Document doc) {
        return doc.select("form#Form_Login_form").first();
    }

    /**
     * Build the login request from the login form: every named field of the
     * form (hidden form_id, model_id, last_uri, the submit button) with the
     * email, the password and "remember" filled in.
     * @param form the login form
     * @param email the account email
     * @param password the account password
     * @return the form parameters
     */
    public static List<NameValuePair> buildLoginParams(Element form, String email, String password) {
        List<NameValuePair> params = new ArrayList<NameValuePair>();
        for (Element input : form.select("input[name]")) {
            String name = input.attr("name");
            if ("email".equals(name)) {
                params.add(new BasicNameValuePair(name, email));
            } else if ("password".equals(name)) {
                params.add(new BasicNameValuePair(name, password));
            } else if ("checkbox".equalsIgnoreCase(input.attr("type"))) {
                if ("remember".equals(name)) {
                    params.add(new BasicNameValuePair(name, input.attr("value")));
                }
            } else {
                params.add(new BasicNameValuePair(name, input.attr("value")));
            }
        }
        return params;
    }

    /**
     * Tell whether a page is shown to a logged-in user: anonymous visitors
     * get the "Přihlásit" (log in) link and the login form on every page.
     * @param doc the homepage
     * @return true if the page has the site's top bar but neither the login
     * link nor the login form
     */
    public static boolean isLoggedIn(Document doc) {
        return !doc.select("#topBar").isEmpty()
                && doc.select("a[href*=/account/login]").isEmpty()
                && findLoginForm(doc) == null;
    }

    /**
     * Read the error shown on the login page.
     * @param doc the page returned by the login request
     * @return the error text, or an empty string if there is none
     */
    public static String findLoginError(Document doc) {
        Element error = doc.select(".alert-danger, .error, .help-block").first();
        return error == null ? "" : error.text().trim();
    }

    private void resetLogin(){
        loginsuccessful = false;
        username = "";
        password = "";
    }

}
