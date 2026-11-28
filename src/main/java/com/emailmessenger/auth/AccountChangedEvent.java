package com.emailmessenger.auth;

/**
 * Published when the signed-in user's profile, email or signed-in devices
 * change. Fanned out as the SSE event {@code account-changed}
 * ({@code docs/API.md} §5.24); a device whose token was just revoked learns
 * it from the 401 on its follow-up fetch.
 */
public record AccountChangedEvent(Long userId, Change change) {

    public enum Change {
        PROFILE("profile"),
        EMAIL("email"),
        DEVICES("devices");

        private final String wireName;

        Change(String wireName) {
            this.wireName = wireName;
        }

        public String wireName() {
            return wireName;
        }
    }
}
