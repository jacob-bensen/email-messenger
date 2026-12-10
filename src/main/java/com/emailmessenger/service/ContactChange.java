package com.emailmessenger.service;

/**
 * One detail of a member's contact card that differs from their previous
 * signature (docs/API.md §5.6 {@code contactChanges}). {@code field} is
 * "title", "company" or "phone"; {@code label} is the phone's label (or null);
 * {@code text} is the server-worded timeline line clients show as-is.
 */
public record ContactChange(String field, String label, String from, String to, String text) {}
