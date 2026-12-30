package com.emailmessenger.push;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECFieldFp;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;

/**
 * The two pieces of cryptography Web Push needs, both on P-256: encrypting a
 * message so only the browser can read it, not the push service in between
 * (RFC 8291, {@code aes128gcm}), and the signed token that says who sends it
 * (RFC 8292, VAPID).
 */
final class WebPushCrypto {

    private static final int RECORD_SIZE = 4096;
    private static final int POINT_LENGTH = 65;
    private static final int AUTH_LENGTH = 16;
    private static final SecureRandom RANDOM = new SecureRandom();

    private WebPushCrypto() {}

    static KeyPair newKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"), RANDOM);
            return generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] encrypt(byte[] message, byte[] browserKey, byte[] authSecret) throws GeneralSecurityException {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        return encrypt(message, browserKey, authSecret, newKeyPair(), salt);
    }

    static byte[] encrypt(byte[] message, byte[] browserKey, byte[] authSecret, KeyPair ours, byte[] salt)
            throws GeneralSecurityException {
        byte[] ourPublic = encodePoint((ECPublicKey) ours.getPublic());
        KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
        agreement.init(ours.getPrivate());
        agreement.doPhase(decodePoint(browserKey), true);

        byte[] prkKey = hmac(authSecret, agreement.generateSecret());
        byte[] ikm = hmac(prkKey, ascii("WebPush: info"), new byte[] {0}, browserKey, ourPublic, new byte[] {1});
        byte[] prk = hmac(salt, ikm);
        byte[] key = Arrays.copyOf(hmac(prk, ascii("Content-Encoding: aes128gcm"), new byte[] {0, 1}), 16);
        byte[] nonce = Arrays.copyOf(hmac(prk, ascii("Content-Encoding: nonce"), new byte[] {0, 1}), 12);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        // 2 marks the last (here only) record.
        byte[] sealed = cipher.doFinal(ByteBuffer.allocate(message.length + 1).put(message).put((byte) 2).array());
        return ByteBuffer.allocate(salt.length + 4 + 1 + ourPublic.length + sealed.length)
                .put(salt).putInt(RECORD_SIZE).put((byte) ourPublic.length).put(ourPublic).put(sealed).array();
    }

    /** The {@code Authorization} header for a push service, valid until {@code expires} (24 h at most). */
    static String authorization(String audience, String contact, Instant expires, PrivateKey key, String publicKey)
            throws GeneralSecurityException {
        String unsigned = base64(ascii("{\"typ\":\"JWT\",\"alg\":\"ES256\"}")) + "."
                + base64(("{\"aud\":\"" + audience + "\",\"exp\":" + expires.getEpochSecond()
                        + ",\"sub\":\"" + contact + "\"}").getBytes(StandardCharsets.UTF_8));
        Signature signature = Signature.getInstance("SHA256withECDSAinP1363Format");
        signature.initSign(key);
        signature.update(ascii(unsigned));
        return "vapid t=" + unsigned + "." + base64(signature.sign()) + ", k=" + publicKey;
    }

    /** Whether a browser's two keys can be used at all: the point is on the curve, the secret is 16 bytes. */
    static boolean usable(String browserKey, String authSecret) {
        try {
            decodePoint(bytes(browserKey));
            return bytes(authSecret).length == AUTH_LENGTH;
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return false;
        }
    }

    static byte[] encodePoint(ECPublicKey key) {
        return ByteBuffer.allocate(POINT_LENGTH).put((byte) 4)
                .put(unsigned32(key.getW().getAffineX())).put(unsigned32(key.getW().getAffineY())).array();
    }

    static ECPublicKey decodePoint(byte[] point) throws GeneralSecurityException {
        if (point.length != POINT_LENGTH || point[0] != 4) {
            throw new GeneralSecurityException("Not an uncompressed P-256 point");
        }
        AlgorithmParameters parameters = AlgorithmParameters.getInstance("EC");
        parameters.init(new ECGenParameterSpec("secp256r1"));
        ECParameterSpec curve = parameters.getParameterSpec(ECParameterSpec.class);
        BigInteger x = new BigInteger(1, Arrays.copyOfRange(point, 1, 33));
        BigInteger y = new BigInteger(1, Arrays.copyOfRange(point, 33, 65));
        BigInteger p = ((ECFieldFp) curve.getCurve().getField()).getP();
        BigInteger right = x.pow(3).add(curve.getCurve().getA().multiply(x)).add(curve.getCurve().getB());
        if (x.compareTo(p) >= 0 || y.compareTo(p) >= 0 || !y.pow(2).mod(p).equals(right.mod(p))) {
            throw new GeneralSecurityException("Not a point on P-256");
        }
        return (ECPublicKey) KeyFactory.getInstance("EC")
                .generatePublic(new ECPublicKeySpec(new ECPoint(x, y), curve));
    }

    static PrivateKey decodePrivate(byte[] pkcs8) throws GeneralSecurityException {
        return KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
    }

    static String base64(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static byte[] bytes(String base64) {
        return Base64.getUrlDecoder().decode(base64);
    }

    private static byte[] unsigned32(BigInteger value) {
        byte[] raw = value.toByteArray(); // may lead with a sign byte, or be short
        byte[] out = new byte[32];
        int length = Math.min(raw.length, 32);
        System.arraycopy(raw, raw.length - length, out, 32 - length, length);
        return out;
    }

    private static byte[] hmac(byte[] key, byte[]... parts) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        for (byte[] part : parts) {
            mac.update(part);
        }
        return mac.doFinal();
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }
}
