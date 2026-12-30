package com.emailmessenger.auth;

/** Somebody is signed in to an account that was deleted, or whose email changed, elsewhere. */
public class AccountGoneException extends IllegalStateException {

    AccountGoneException(String email) {
        super("Authenticated principal has no User record: " + email);
    }
}
