package com.emailmessenger.domain;

/** Where a {@link Participant}'s display name came from (docs/API.md §5.6). */
public enum NameSource {
    /** The From header of mail they sent. */
    SENDER,
    /** Somebody else's recipient list, or the account's own display name. */
    OTHER,
    /** Read out of their email signature. */
    SIGNATURE,
    /** No name: their signature was looked at and gave none. */
    NONE
}
