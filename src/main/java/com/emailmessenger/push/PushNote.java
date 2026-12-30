package com.emailmessenger.push;

/**
 * What one notification shows, read by {@code static/push-sw.js}.
 *
 * @param url where a click leads
 * @param tag a later notification with the same tag replaces this one
 */
record PushNote(String title, String body, String url, String tag) {}
