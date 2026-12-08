package com.emailmessenger.domain;

/**
 * A change to the user's mailboxes, account or signed-in devices that other open clients should
 * pick up, published by the shared services (website and API alike) and
 * fanned out by {@code ChatEventStream} as {@link Kind#eventName()}
 * ({@code docs/API.md} §5.24). Carries no payload: clients refetch.
 */
public record UserSettingsChangedEvent(Long userId, Kind kind) {

    public enum Kind {
        /** Connect, reconnect, remove, signature, sync frequency, default sender. */
        MAILBOXES("mailboxes-changed"),
        /** Display name, email address, email verification, plan / subscription. */
        ACCOUNT("account-changed"),
        /** A signed-in device (API token) was added or signed out. */
        DEVICES("devices-changed");

        private final String eventName;

        Kind(String eventName) {
            this.eventName = eventName;
        }

        public String eventName() {
            return eventName;
        }
    }

    public static UserSettingsChangedEvent mailboxes(User user) {
        return new UserSettingsChangedEvent(user.getId(), Kind.MAILBOXES);
    }

    public static UserSettingsChangedEvent account(User user) {
        return new UserSettingsChangedEvent(user.getId(), Kind.ACCOUNT);
    }

    public static UserSettingsChangedEvent devices(Long userId) {
        return new UserSettingsChangedEvent(userId, Kind.DEVICES);
    }
}
