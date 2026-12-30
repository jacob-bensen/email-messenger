package com.emailmessenger.push;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URI;
import java.util.List;
import java.util.Locale;

/**
 * @param contact      where a push service can reach the operator of this server
 * @param allowedHosts the browsers' push services: endpoints come from the
 *                     client, and this server must not post to any other host.
 *                     ".example.com" also covers its subdomains.
 */
@ConfigurationProperties("push")
public record PushProperties(
        @DefaultValue("mailto:privacy@conexusmail.com") String contact,
        @DefaultValue({"fcm.googleapis.com", ".push.services.mozilla.com", ".push.apple.com",
                ".notify.windows.com"}) List<String> allowedHosts) {

    boolean allows(String endpoint) {
        URI uri;
        try {
            uri = URI.create(endpoint);
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                || uri.getPort() != -1) {
            return false;
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        return allowedHosts.stream().anyMatch(allowed ->
                allowed.startsWith(".") ? host.endsWith(allowed) : host.equals(allowed));
    }
}
