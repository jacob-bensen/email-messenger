package com.emailmessenger.push;

import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECPrivateKeySpec;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class WebPushCryptoTest {

    private static final String BROWSER_KEY =
            "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4";
    private static final String AUTH = "BTBZMqHH6r4Tts7J_aSIgg";

    /** The worked example of RFC 8291, section 5 and appendix A. */
    @Test
    void encryptsTheExampleOfTheStandard() throws Exception {
        ECPublicKey ourPublic = WebPushCrypto.decodePoint(WebPushCrypto.bytes(
                "BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8"));
        PrivateKey ourPrivate = KeyFactory.getInstance("EC").generatePrivate(new ECPrivateKeySpec(
                new BigInteger(1, WebPushCrypto.bytes("yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw")),
                ourPublic.getParams()));

        byte[] sealed = WebPushCrypto.encrypt(
                "When I grow up, I want to be a watermelon".getBytes(StandardCharsets.UTF_8),
                WebPushCrypto.bytes(BROWSER_KEY), WebPushCrypto.bytes(AUTH),
                new KeyPair(ourPublic, ourPrivate), WebPushCrypto.bytes("DGv6ra1nlYgDCS1FRnbzlw"));

        assertThat(WebPushCrypto.base64(sealed)).isEqualTo("DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27ml"
                + "mlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXL"
                + "WyouBWLVWGNWQexSgSxsj_Qulcy4a-fN");
    }

    @Test
    void theSenderTokenIsSignedWithTheServerKey() throws Exception {
        KeyPair pair = WebPushCrypto.newKeyPair();
        String header = WebPushCrypto.authorization("https://push.example.net", "mailto:a@example.com",
                Instant.ofEpochSecond(1_800_000_000), pair.getPrivate(), "KEY");

        assertThat(header).startsWith("vapid t=").endsWith(", k=KEY");
        String[] parts = header.substring("vapid t=".length(), header.indexOf(',')).split("\\.");
        assertThat(new String(WebPushCrypto.bytes(parts[1]), StandardCharsets.UTF_8)).isEqualTo(
                "{\"aud\":\"https://push.example.net\",\"exp\":1800000000,\"sub\":\"mailto:a@example.com\"}");
        Signature signature = Signature.getInstance("SHA256withECDSAinP1363Format");
        signature.initVerify(pair.getPublic());
        signature.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
        assertThat(signature.verify(WebPushCrypto.bytes(parts[2]))).isTrue();
    }

    @Test
    void refusesKeysThatAreNoKeys() {
        byte[] offCurve = WebPushCrypto.bytes(BROWSER_KEY);
        offCurve[64] ^= 1;

        assertThat(WebPushCrypto.usable(BROWSER_KEY, AUTH)).isTrue();
        assertThat(WebPushCrypto.usable(WebPushCrypto.base64(offCurve), AUTH)).isFalse();
        assertThat(WebPushCrypto.usable("***", AUTH)).isFalse();
        assertThat(WebPushCrypto.usable(BROWSER_KEY, "AAAA")).isFalse();
    }
}
