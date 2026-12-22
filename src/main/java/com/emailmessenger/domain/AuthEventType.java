package com.emailmessenger.domain;

public enum AuthEventType {
    LOGIN_SUCCESS,
    LOGIN_FAILURE,
    ACCOUNT_LOCKED,
    PASSWORD_CHANGED,
    EMAIL_CHANGED,
    /** Wrong current password when changing the password or email while signed in. */
    PASSWORD_CHECK_FAILED,
    PASSWORD_RESET_COMPLETED
}
