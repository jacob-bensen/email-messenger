package com.emailmessenger.push;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Duration;

/** Hands one encrypted notification to the push service of one browser. */
@Component
class PushSender {

    private static final Logger log = LoggerFactory.getLogger(PushSender.class);

    /** How long the push service keeps it for a device that is off. */
    private static final Duration KEEP = Duration.ofDays(1);
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final int MAX_TOPIC = 32;

    /** {@code GONE}: the browser dropped the subscription, so forget it. */
    enum Outcome { SENT, GONE, FAILED }

    private final PushServerKeys serverKeys;
    private final PushProperties properties;
    private final ObjectMapper json;
    private final Clock clock;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();

    PushSender(PushServerKeys serverKeys, PushProperties properties, ObjectMapper json, Clock clock) {
        this.serverKeys = serverKeys;
        this.properties = properties;
        this.json = json;
        this.clock = clock;
    }

    Outcome send(String endpoint, String browserKey, String authSecret, PushNote note) {
        URI uri = URI.create(endpoint);
        try {
            int status = post(request(uri, browserKey, authSecret, note));
            if (status == 404 || status == 410) {
                return Outcome.GONE;
            }
            if (status / 100 != 2) {
                log.warn("Push service {} answered {}", uri.getHost(), status);
                return Outcome.FAILED;
            }
            return Outcome.SENT;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Outcome.FAILED;
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            log.warn("Push to {} failed: {}", uri.getHost(), e.toString());
            return Outcome.FAILED;
        }
    }

    /** Seam for tests. */
    int post(HttpRequest request) throws IOException, InterruptedException {
        return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private HttpRequest request(URI uri, String browserKey, String authSecret, PushNote note)
            throws GeneralSecurityException, JsonProcessingException {
        PushServerKeys.Keys keys = serverKeys.get();
        byte[] body = WebPushCrypto.encrypt(json.writeValueAsBytes(note),
                WebPushCrypto.bytes(browserKey), WebPushCrypto.bytes(authSecret));
        String audience = uri.getScheme() + "://" + uri.getAuthority();
        return HttpRequest.newBuilder(uri)
                .timeout(TIMEOUT)
                .header("Authorization", WebPushCrypto.authorization(audience, properties.contact(),
                        clock.instant().plus(Duration.ofHours(12)), keys.privateKey(), keys.publicKey()))
                .header("Content-Encoding", "aes128gcm")
                .header("Content-Type", "application/octet-stream")
                .header("TTL", String.valueOf(KEEP.toSeconds()))
                .header("Urgency", "high")
                // For a device that is off, only the newest per chat is kept.
                .header("Topic", note.tag().substring(0, Math.min(MAX_TOPIC, note.tag().length())))
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
    }
}
