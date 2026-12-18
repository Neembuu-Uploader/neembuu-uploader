/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.accounts;

import java.util.logging.Level;
import neembuu.uploader.exceptions.NUException;
import neembuu.uploader.exceptions.accounts.NUInvalidLoginException;
import neembuu.uploader.interfaces.abstractimpl.AbstractAccount;
import neembuu.uploader.utils.NULogger;

/**
 * Optional Catbox.moe account. The Catbox API does not log in with a
 * username/password: uploads are tied to an account by its userhash (shown
 * on the Catbox.moe account page). Put any name (e.g. the Catbox username)
 * as username and the userhash as password.
 * <p>
 * The API has no way to check a userhash without changing something, so it
 * is not checked here: a wrong userhash makes the upload fail with the
 * error message Catbox answers with.
 */
public class CatboxAccount extends AbstractAccount{

    public CatboxAccount() {
        KEY_USERNAME = "catboxusername";
        KEY_PASSWORD = "catboxuserhash";
        HOSTNAME = "Catbox.moe";
    }

    /**
     * @return the userhash of the account
     */
    public String getUserhash() {
        return password.trim();
    }

    /**
     * @param userhash the userhash given by the user
     * @return true if it looks like a userhash: not empty, letters and digits only
     */
    public static boolean isValidUserhash(String userhash) {
        return userhash != null && userhash.trim().matches("[A-Za-z0-9]+");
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
            if (!isValidUserhash(getPassword())) {
                throw new NUInvalidLoginException(getUsername(), HOSTNAME);
            }
            loginsuccessful = true;
            username = getUsername();
            password = getPassword();
            NULogger.getLogger().info("Catbox.moe userhash set: uploads will be added to the account");
        } catch(NUException ex){
            resetLogin();
            ex.printError();
            accountUIShow().setVisible(true);
        }
    }

    private void resetLogin(){
        loginsuccessful = false;
        username = "";
        password = "";
    }
}
