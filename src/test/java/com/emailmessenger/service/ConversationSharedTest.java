package com.emailmessenger.service;

import com.emailmessenger.domain.Attachment;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ConversationSharedTest {

    private static final SenderView ADA = new SenderView("ada@acme.com", "Ada", "A");
    private static final SenderView ME = new SenderView("me@example.com", "Me", "M");

    @Test
    void listsFilesAndLinksNewestFirstWithTheirMessage() {
        Attachment menu = new Attachment(null, "menu.pdf", "application/pdf", 10L, null);
        Attachment photo = new Attachment(null, "photo.jpg", "image/jpeg", 20L, null);
        photo.markContentStored(21L);
        ChatConversation chat = chat(
                run(ADA, false,
                        bubble(1L, "<p>See <a href=\"https://www.example.com/menu\">Today's menu</a></p>",
                                LocalDateTime.of(2026, 1, 1, 9, 0), menu)),
                run(ME, true,
                        bubble(2L, "<p><a href=\"http://docs.acme.com/x?y=1\">http://docs.acme.com/x?y=1</a></p>",
                                LocalDateTime.of(2026, 1, 2, 9, 0), photo)));

        ConversationShared shared = ConversationShared.of(chat);

        assertThat(shared.files()).extracting(ConversationShared.SharedFile::filename)
                .containsExactly("photo.jpg", "menu.pdf");
        ConversationShared.SharedFile newest = shared.files().get(0);
        assertThat(newest.messageId()).isEqualTo(2L);
        assertThat(newest.outbound()).isTrue();
        assertThat(newest.downloadable()).isTrue();
        assertThat(newest.sizeBytes()).isEqualTo(21L);
        assertThat(newest.previewable()).isTrue();
        assertThat(shared.files().get(1).downloadable()).isFalse();
        assertThat(shared.files().get(1).previewable()).isFalse();
        assertThat(shared.media()).extracting(ConversationShared.SharedFile::filename).containsExactly("photo.jpg");
        assertThat(shared.files().get(1).sender()).isEqualTo(ADA);

        assertThat(shared.links()).extracting(ConversationShared.SharedLink::url)
                .containsExactly("http://docs.acme.com/x?y=1", "https://www.example.com/menu");
        assertThat(shared.links().get(0).text()).isNull();
        assertThat(shared.links().get(0).host()).isEqualTo("docs.acme.com");
        assertThat(shared.links().get(1).text()).isEqualTo("Today's menu");
        assertThat(shared.links().get(1).host()).isEqualTo("example.com");
        assertThat(shared.links().get(1).messageId()).isEqualTo(1L);
    }

    @Test
    void keepsOnlyTheNewestCopyOfALinkAndSkipsNonWebLinks() {
        ChatConversation chat = chat(
                run(ADA, false,
                        bubble(1L, "<a href=\"https://acme.com\">acme.com</a>", LocalDateTime.of(2026, 1, 1, 9, 0)),
                        bubble(2L, "<a href=\"mailto:ada@acme.com\">mail</a> <a href=\"ftp://x.y/z\">f</a>"
                                + " <a href=\"https://\">empty</a> <a href=\"#top\">top</a>"
                                + " <a href=\"https://acme.com\">again</a>", LocalDateTime.of(2026, 1, 2, 9, 0))));

        ConversationShared shared = ConversationShared.of(chat);

        assertThat(shared.links()).hasSize(1);
        assertThat(shared.links().get(0).messageId()).isEqualTo(2L);
        assertThat(shared.links().get(0).text()).isEqualTo("again");
        assertThat(shared.files()).isEmpty();
        assertThat(shared.isEmpty()).isFalse();
    }

    @Test
    void capsEachListAt200() {
        List<BubbleMessage> bubbles = new ArrayList<>();
        for (long i = 1; i <= 250; i++) {
            bubbles.add(bubble(i, "<a href=\"https://acme.com/" + i + "\">x</a>",
                    LocalDateTime.of(2026, 1, 1, 0, 0).plusMinutes(i),
                    new Attachment(null, "f" + i + ".txt", "text/plain", 1L, null)));
        }
        ConversationShared shared = ConversationShared.of(chat(
                new SenderBubbleRun(ADA, new ThreadRef(1L, "s"), bubbles, false)));

        assertThat(shared.files()).hasSize(ConversationShared.MAX_ITEMS);
        assertThat(shared.files().get(0).filename()).isEqualTo("f250.txt");
        assertThat(shared.links()).hasSize(ConversationShared.MAX_ITEMS);
        assertThat(shared.links().get(0).url()).isEqualTo("https://acme.com/250");
    }

    @Test
    void readsTheHostOfLooseUrls() {
        assertThat(ConversationShared.webHost("https://WWW.Acme.com:8443/a b|c")).isEqualTo("acme.com");
        assertThat(ConversationShared.webHost("https://user@host.example/path")).isEqualTo("host.example");
        assertThat(ConversationShared.webHost("javascript:alert(1)")).isNull();
        assertThat(ConversationShared.webHost("https://example.com/" + "a".repeat(2100))).isNull();
    }

    private static ChatConversation chat(SenderBubbleRun... runs) {
        return new ChatConversation("k", "Ada", "A", List.of(), 1, List.of(runs));
    }

    private static SenderBubbleRun run(SenderView sender, boolean outbound, BubbleMessage... messages) {
        return new SenderBubbleRun(sender, new ThreadRef(1L, "s"), List.of(messages), outbound);
    }

    private static BubbleMessage bubble(Long id, String html, LocalDateTime at, Attachment... attachments) {
        return new BubbleMessage(id, html, at, List.of(attachments), false, null, false, null, null, List.of());
    }
}
