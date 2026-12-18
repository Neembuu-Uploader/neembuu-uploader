/*
 * Copyright (C) 2026 Neembuu Uploader contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package neembuu.uploader.accounts;

import java.util.logging.Level;
import neembuu.uploader.exceptions.accounts.NUInvalidLoginException;
import neembuu.uploader.httpclient.NUHttpClient;
import neembuu.uploader.interfaces.abstractimpl.AbstractAccount;
import neembuu.uploader.translation.Translation;
import neembuu.uploader.uploaders.api._mega.MegaApi;
import neembuu.uploader.uploaders.api._mega.MegaApiException;
import neembuu.uploader.uploaders.api._mega.MegaSession;
import neembuu.uploader.utils.NULogger;

/**
 * MEGA account (e-mail and password). Logging in derives the password key
 * on this computer (the password never leaves it), decrypts the master key
 * and the session id.
 *
 * @author Neembuu Uploader contributors
 */
public class MegaAccount extends AbstractAccount {

    private volatile MegaSession session;

    public MegaAccount() {
        KEY_USERNAME = "megausername";
        KEY_PASSWORD = "megapassword";
        HOSTNAME = "Mega.nz";
    }

    /**
     * @return the logged in session, or null
     */
    public MegaSession getSession() {
        return session;
    }

    @Override
    public void disableLogin() {
        resetLogin();
        hostsAccountUI().hostUI(HOSTNAME).setEnabled(false);
        hostsAccountUI().hostUI(HOSTNAME).setSelected(false);
        updateSelectedHostsLabel();
        NULogger.getLogger().log(Level.INFO, "{0} account disabled", getHOSTNAME());
    }

    @Override
    public void login() {
        loginsuccessful = false;
        try {
            NULogger.getLogger().info("Trying to log in to MEGA");
            MegaApi api = new MegaApi(NUHttpClient.getHttpClient(), null);
            session = api.login(getUsername(), getPassword());
            loginsuccessful = true;
            username = getUsername();
            password = getPassword();
            hostsAccountUI().hostUI(HOSTNAME).setEnabled(true);
            NULogger.getLogger().info("MEGA login successful");
        } catch (MegaApiException ex) {
            resetLogin();
            if (ex.getCode() == MegaApiException.ENOENT) {
                new NUInvalidLoginException(getUsername(), HOSTNAME).printError();
            } else {
                NULogger.getLogger().log(Level.INFO, "MEGA login failed: {0}", ex.getMessage());
                String reason = ex.getCode() == MegaApiException.EMFAREQUIRED
                        ? "Accounts with two-factor authentication are not supported"
                        : Translation.T().loginerror();
                showWarningMessage(reason, HOSTNAME);
            }
            accountUIShow().setVisible(true);
        } catch (Exception ex) {
            resetLogin();
            NULogger.getLogger().log(Level.INFO, "MEGA login failed: {0}", ex);
            showWarningMessage(Translation.T().loginerror(), HOSTNAME);
            accountUIShow().setVisible(true);
        }
    }

    private void resetLogin() {
        session = null;
        loginsuccessful = false;
        username = "";
        password = "";
    }
}
