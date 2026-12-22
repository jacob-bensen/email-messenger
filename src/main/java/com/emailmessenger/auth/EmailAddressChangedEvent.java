package com.emailmessenger.auth;

/** A user's sign-in address moved away from {@code previousEmail}; {@code displayName} may be null. */
record EmailAddressChangedEvent(Long userId, String previousEmail, String displayName) {}
