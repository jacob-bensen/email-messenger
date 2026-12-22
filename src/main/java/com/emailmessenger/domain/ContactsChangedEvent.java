package com.emailmessenger.domain;

/**
 * The user renamed a contact or cleared its name; fanned out by
 * {@code ChatEventStream} as {@code contacts-changed} ({@code docs/API.md} §5.24).
 *
 * @param email the contact's address, lowercased
 */
public record ContactsChangedEvent(Long userId, String email) {}
