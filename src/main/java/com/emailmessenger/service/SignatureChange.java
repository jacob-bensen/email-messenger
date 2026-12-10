package com.emailmessenger.service;

/**
 * One field of a sender's contact card that differs from their previous
 * signature (docs/API.md §5.6 {@code messages[].signatureChanges}). A null
 * {@code from} means added, a null {@code to} removed.
 */
public record SignatureChange(String field, String from, String to, String text) {}
