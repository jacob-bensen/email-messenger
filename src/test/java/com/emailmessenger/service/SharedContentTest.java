package com.emailmessenger.service;

import com.emailmessenger.domain.Attachment;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SharedContentTest {

    private static final SenderView ADA = new SenderView("ada@acme.com", "Ada Lovelace", "AL");
    private static final SenderView ME = new SenderView("me@example.com", "", "ME");

    @Test
    void anchorsAndBareUrlsInOrder() {
        List<SharedContent.Found> found = SharedContent.linksIn(
                "<p>See <a href=\"https://docs.example.com/agenda\">the agenda</a> and www.acme.com/x.</p>"
                        + "<p>Also (http://foo.example/a_(b)) and https://bar.example/q?x=1, ok?</p>");
        assertThat(found).containsExactly(
                new SharedContent.Found("https://docs.example.com/agenda", "the agenda"),
                new SharedContent.Found("https://www.acme.com/x", null),
                new SharedContent.Found("http://foo.example/a_(b)", null),
                new SharedContent.Found("https://bar.example/q?x=1", null));
    }

    @Test
    void anchorTextThatIsTheUrlIsNotALabel() {
        assertThat(SharedContent.linksIn("<a href=\"https://acme.com/\">acme.com</a>"))
                .containsExactly(new SharedContent.Found("https://acme.com/", null));
        assertThat(SharedContent.linksIn("<a href=\"https://acme.com\">HTTPS://ACME.COM/</a>"))
                .containsExactly(new SharedContent.Found("https://acme.com", null));
    }

    @Test
    void skipsNonWebLinksImagesAndOverlongUrls() {
        String longUrl = "https://x.example/" + "a".repeat(2100);
        assertThat(SharedContent.linksIn(
                "<a href=\"mailto:a@b.com\">mail</a><a href=\"tel:+1555\">call</a>"
                        + "<img src=\"https://img.example/x.png\"><a href=\"" + longUrl + "\">long</a>"
                        + "<a href=\"https://\">empty</a>"))
                .isEmpty();
        assertThat(SharedContent.linksIn(null)).isEmpty();
        assertThat(SharedContent.linksIn("  ")).isEmpty();
    }

    @Test
    void bareUrlInsideAnAnchorIsCountedOnce() {
        assertThat(SharedContent.linksIn("<a href=\"https://acme.com/a\">https://acme.com/a</a>"))
                .hasSize(1);
    }

    @Test
    void trimsTrailingPunctuationAndUnbalancedBrackets() {
        assertThat(SharedContent.trimTail("https://a.example/x).")).isEqualTo("https://a.example/x");
        assertThat(SharedContent.trimTail("https://a.example/(x)")).isEqualTo("https://a.example/(x)");
        assertThat(SharedContent.trimTail("https://a.example/x\"]!")).isEqualTo("https://a.example/x");
    }

    @Test
    void longLabelsAreCut() {
        String text = "y".repeat(300);
        assertThat(SharedContent.linksIn("<a href=\"https://a.example\">" + text + "</a>").get(0).text())
                .hasSize(200);
    }

    @Test
    void newestFirstDedupedWithFilesFromBothSides() {
        Attachment menu = new Attachment(null, "menu.pdf", "application/pdf", 10L, null);
        Attachment photo = new Attachment(null, "photo.jpg", "image/jpeg", 20L, null);
        BubbleMessage old = bubble(1L, "<p>https://a.example and https://b.example</p>",
                LocalDateTime.of(2026, 1, 1, 9, 0), List.of(menu), false);
        BubbleMessage mine = bubble(2L, "<p>Again: https://a.example</p>",
                LocalDateTime.of(2026, 1, 2, 9, 0), List.of(photo), true);
        ChatConversation chat = new ChatConversation("k", "Ada", "AL", List.of(), 1, List.of(
                new SenderBubbleRun(ADA, new ThreadRef(7L, "Lunch"), List.of(old), false),
                new SenderBubbleRun(ME, new ThreadRef(7L, "Lunch"), List.of(mine), true)));

        SharedContent shared = SharedContent.of(chat);

        assertThat(shared.fileCount()).isEqualTo(2);
        assertThat(shared.files()).extracting(SharedContent.SharedFile::filename)
                .containsExactly("photo.jpg", "menu.pdf");
        assertThat(shared.files().get(0).image()).isTrue();
        assertThat(shared.files().get(0).from()).isEqualTo("You");
        assertThat(shared.files().get(1).from()).isEqualTo("Ada Lovelace");
        assertThat(shared.files().get(1).messageId()).isEqualTo(1L);
        assertThat(shared.linkCount()).isEqualTo(2);
        assertThat(shared.links()).extracting(SharedContent.SharedLink::url)
                .containsExactly("https://a.example", "https://b.example");
        assertThat(shared.links().get(0).messageId()).isEqualTo(2L);
        assertThat(shared.links().get(0).outbound()).isTrue();
        assertThat(shared.links().get(1).display()).isEqualTo("b.example");
        assertThat(shared.isEmpty()).isFalse();
    }

    @Test
    void capsEachListButCountsEverything() {
        StringBuilder html = new StringBuilder();
        for (int i = 0; i < 250; i++) {
            html.append("https://l").append(i).append(".example ");
        }
        ChatConversation chat = new ChatConversation("k", "Ada", "AL", List.of(), 1, List.of(
                new SenderBubbleRun(ADA, new ThreadRef(7L, "Lunch"),
                        List.of(bubble(1L, html.toString(), null, List.of(), false)), false)));

        SharedContent shared = SharedContent.of(chat);

        assertThat(shared.links()).hasSize(SharedContent.MAX_ITEMS);
        assertThat(shared.linkCount()).isEqualTo(250);
        assertThat(shared.files()).isEmpty();
        assertThat(shared.links().get(0).sentAtEpochMilli()).isNull();
    }

    private static BubbleMessage bubble(Long id, String html, LocalDateTime at, List<Attachment> files,
                                        boolean outbound) {
        return new BubbleMessage(id, html, at, files, outbound, null, false, null, null);
    }
}
