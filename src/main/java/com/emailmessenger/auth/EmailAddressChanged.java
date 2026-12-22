package com.emailmessenger.auth;

/** An account's sign-in address was replaced; {@code previousEmail} is the one it had. */
record EmailAddressChanged(Long userId, String displayName, String previousEmail) {}
