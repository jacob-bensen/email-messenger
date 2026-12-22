package com.emailmessenger.domain;

public enum AuthEventType {
    LOGIN_SUCCESS,
    LOGIN_FAILURE,
    ACCOUNT_LOCKED,
    /** A signed-in user gave a wrong current password when changing the password or email. */
    CURRENT_PASSWORD_FAILURE,
    PASSWORD_CHANGED,
    EMAIL_CHANGED,
    PASSWORD_RESET_COMPLETED
}
