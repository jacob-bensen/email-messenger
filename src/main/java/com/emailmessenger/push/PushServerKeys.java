package com.emailmessenger.push;

import com.emailmessenger.email.CredentialEncryptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.interfaces.ECPublicKey;
import java.util.Optional;

/**
 * This server's Web Push key pair. Made on first use and kept in the
 * database, so there is nothing to configure and it survives restarts.
 */
@Component
class PushServerKeys {

    private static final Logger log = LoggerFactory.getLogger(PushServerKeys.class);

    record Keys(String publicKey, PrivateKey privateKey) {}

    private final JdbcClient jdbc;
    private final CredentialEncryptor encryptor;
    private volatile Keys keys;

    PushServerKeys(JdbcClient jdbc, CredentialEncryptor encryptor) {
        this.jdbc = jdbc;
        this.encryptor = encryptor;
    }

    synchronized Keys get() {
        if (keys == null) {
            keys = load().orElseGet(this::create);
        }
        return keys;
    }

    private Optional<Keys> load() {
        return jdbc.sql("SELECT public_key, private_key FROM push_server_keys WHERE id = 1")
                .query((row, n) -> new String[] {row.getString(1), row.getString(2)})
                .optional()
                .flatMap(stored -> {
                    try {
                        return Optional.of(new Keys(stored[0],
                                WebPushCrypto.decodePrivate(WebPushCrypto.bytes(encryptor.decrypt(stored[1])))));
                    } catch (GeneralSecurityException | RuntimeException e) {
                        // The encryption password changed. Browsers subscribed with the old
                        // key cannot be reached any more; they subscribe again on their next visit.
                        log.warn("Stored push key cannot be decrypted; making a new one");
                        jdbc.sql("DELETE FROM push_subscriptions").update();
                        jdbc.sql("DELETE FROM push_server_keys").update();
                        return Optional.empty();
                    }
                });
    }

    private Keys create() {
        KeyPair pair = WebPushCrypto.newKeyPair();
        String publicKey = WebPushCrypto.base64(WebPushCrypto.encodePoint((ECPublicKey) pair.getPublic()));
        try {
            jdbc.sql("INSERT INTO push_server_keys (id, public_key, private_key) VALUES (1, ?, ?)")
                    .params(publicKey, encryptor.encrypt(WebPushCrypto.base64(pair.getPrivate().getEncoded())))
                    .update();
        } catch (DuplicateKeyException e) {
            return load().orElseThrow(); // another instance was first
        }
        return new Keys(publicKey, pair.getPrivate());
    }
}
