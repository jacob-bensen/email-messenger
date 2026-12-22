package com.emailmessenger.auth;

import java.nio.charset.StandardCharsets;

/** The one length rule for a new password: registration, reset and change (docs/API.md §5.20). */
final class PasswordRules {

    enum Verdict { OK, TOO_SHORT, TOO_LONG }

    static final int MIN_LENGTH = 8;
    // BCrypt only reads the first 72 bytes, and Spring's encoder rejects longer input.
    static final int MAX_BYTES = 72;

    private PasswordRules() {}

    static Verdict check(String password) {
        if (password == null || password.length() < MIN_LENGTH) {
            return Verdict.TOO_SHORT;
        }
        return password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES ? Verdict.TOO_LONG : Verdict.OK;
    }
}
