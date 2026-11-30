package com.emailmessenger.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MessageDeliveryStatusTest {

    private static Message message() {
        return new Message(null, null, "s", "b", null, null);
    }

    @Test
    void receivedMailHasNoStatusAndIgnoresTransitions() {
        Message m = message();
        assertThat(m.markDelivered()).isFalse();
        assertThat(m.markFailed("x")).isFalse();
        assertThat(m.getDeliveryStatus()).isNull();
    }

    @Test
    void sentBecomesDeliveredThenFailedAndFailedIsFinal() {
        Message m = message();
        m.markSent();
        assertThat(m.markDelivered()).isTrue();
        assertThat(m.markDelivered()).isFalse();
        assertThat(m.markFailed("550 nope")).isTrue();
        assertThat(m.getDeliveryStatus()).isEqualTo(DeliveryStatus.FAILED);
        assertThat(m.getDeliveryError()).isEqualTo("550 nope");
        assertThat(m.markFailed("again")).isFalse();
        assertThat(m.markDelivered()).isFalse();
        assertThat(m.getDeliveryError()).isEqualTo("550 nope");
    }

    @Test
    void longErrorsAreCappedAt500Characters() {
        Message m = message();
        m.markSent();
        m.markFailed("x".repeat(800));
        assertThat(m.getDeliveryError()).hasSize(500);
    }
}
