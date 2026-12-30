package com.emailmessenger.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RemotePicturesTest {

    @Test
    void picturesKeepTheirAddressAsideUntilAllowed() {
        String html = "<p>Hi</p><img src=\"https://x.example/a.png\" alt=\"Chart\">";

        String blocked = RemotePictures.prepare(html, false);
        assertThat(blocked).doesNotContain(" src=").contains("data-remote-src=\"https://x.example/a.png\"", "alt=\"Chart\"");
        assertThat(RemotePictures.blockedIn(blocked)).isTrue();

        String allowed = RemotePictures.prepare(html, true);
        assertThat(allowed).contains(" src=\"https://x.example/a.png\"", "referrerpolicy=\"no-referrer\"");
        assertThat(RemotePictures.blockedIn(allowed)).isFalse();
    }

    @Test
    void trackingPixelsAndInlinePicturesAreAlwaysDropped() {
        String html = "<p>Hi</p><img src=\"https://t.example/o.gif\" width=\"1\" height=\"1\">"
                + "<img src=\"https://t.example/o.gif\" height=\"0px\"><img alt=\"logo\">";

        assertThat(RemotePictures.prepare(html, true)).isEqualTo("<p>Hi</p>");
        assertThat(RemotePictures.prepare("<img src=\"https://x.example/w\" width=\"100%\">", true)).contains("<img");
    }

    @Test
    void textThatOnlyMentionsTheAttributeIsNotAPicture() {
        assertThat(RemotePictures.blockedIn("<p>data-remote-src=\"x\"</p>")).isFalse();
    }
}
