package com.emailmessenger.service;

import com.emailmessenger.domain.Attachment;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Everything shared in one conversation, newest first (docs/API.md §5.26): its
 * attachments and the web links of its bubbles. Read from the built
 * {@link ChatConversation}, so links come from bodies with quoted replies and
 * signatures already removed and plain-text URLs already linked.
 */
public record ConversationShared(List<SharedFile> files, List<SharedLink> links) {

    static final int MAX_ITEMS = 200;
    static final int MAX_URL_LENGTH = 2048;
    static final int MAX_TEXT_LENGTH = 200;

    public record SharedFile(Long id, String filename, String mimeType, Long sizeBytes, boolean downloadable,
                             boolean previewable, Long messageId, LocalDateTime sentAt, boolean outbound, SenderView sender) {
        public Long sentAtEpochMilli() {
            return epochMilli(sentAt);
        }
    }

    public record SharedLink(String url, String text, String host,
                             Long messageId, LocalDateTime sentAt, boolean outbound, SenderView sender) {
        public Long sentAtEpochMilli() {
            return epochMilli(sentAt);
        }
    }

    /** The files with a thumbnail, for the "Media" grid. */
    public List<SharedFile> media() {
        return files.stream().filter(SharedFile::previewable).toList();
    }

    public boolean isEmpty() {
        return files.isEmpty() && links.isEmpty();
    }

    /** {@code chat} must come from a {@code ChatService} build, which loads every bubble's attachments. */
    public static ConversationShared of(ChatConversation chat) {
        List<SharedFile> files = new ArrayList<>();
        List<SharedLink> links = new ArrayList<>();
        Set<String> seenUrls = new HashSet<>();
        List<SenderBubbleRun> runs = chat.runs();
        for (int r = runs.size() - 1; r >= 0; r--) {
            SenderBubbleRun run = runs.get(r);
            for (int m = run.messages().size() - 1; m >= 0; m--) {
                BubbleMessage message = run.messages().get(m);
                for (Attachment a : message.attachments()) {
                    if (files.size() < MAX_ITEMS) {
                        files.add(new SharedFile(a.getId(), a.getFilename(), a.getMimeType(), a.getSizeBytes(),
                                a.isContentStored(),
                                AttachmentThumbnails.previewable(a.getMimeType(), a.isContentStored()),
                                message.messageId(), message.sentAt(), run.outbound(),
                                run.sender()));
                    }
                }
                if (links.size() < MAX_ITEMS) {
                    collectLinks(message, run, seenUrls, links);
                }
            }
        }
        return new ConversationShared(List.copyOf(files), List.copyOf(links));
    }

    private static void collectLinks(BubbleMessage message, SenderBubbleRun run, Set<String> seenUrls,
                                     List<SharedLink> links) {
        String html = message.bodyHtml();
        if (html == null || html.isBlank()) {
            return;
        }
        for (Element a : Jsoup.parseBodyFragment(html).select("a[href]")) {
            String url = a.attr("href").strip();
            String host = webHost(url);
            if (host == null || !seenUrls.add(url)) {
                continue;
            }
            links.add(new SharedLink(url, visibleText(a.text(), url), host,
                    message.messageId(), message.sentAt(), run.outbound(), run.sender()));
            if (links.size() >= MAX_ITEMS) {
                return;
            }
        }
    }

    /** The URL's host without {@code www.}, or null when it is not an http(s) link we can show. */
    static String webHost(String url) {
        if (url.isEmpty() || url.length() > MAX_URL_LENGTH) {
            return null;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return null;
        }
        String host;
        try {
            host = new URI(url).getHost();
        } catch (URISyntaxException e) {
            // Linkified mail text is not always strict RFC 3986; take the authority by hand.
            String rest = url.substring(url.indexOf("//") + 2);
            int end = rest.length();
            for (char c : new char[] {'/', '?', '#'}) {
                int i = rest.indexOf(c);
                if (i >= 0 && i < end) {
                    end = i;
                }
            }
            host = rest.substring(rest.lastIndexOf('@', end - 1) + 1, end);
            int colon = host.lastIndexOf(':');
            if (colon >= 0 && !host.endsWith("]")) {
                host = host.substring(0, colon);
            }
        }
        if (host == null || host.isBlank()) {
            return null;
        }
        host = host.toLowerCase(Locale.ROOT);
        return host.startsWith("www.") ? host.substring(4) : host;
    }

    private static String visibleText(String text, String url) {
        String shown = text == null ? "" : text.strip();
        if (shown.isEmpty() || shown.equalsIgnoreCase(url) || withoutScheme(shown).equalsIgnoreCase(withoutScheme(url))) {
            return null;
        }
        return shown.length() > MAX_TEXT_LENGTH ? shown.substring(0, MAX_TEXT_LENGTH) : shown;
    }

    private static String withoutScheme(String s) {
        String out = s.replaceFirst("(?i)^https?://", "");
        return out.endsWith("/") ? out.substring(0, out.length() - 1) : out;
    }

    private static Long epochMilli(LocalDateTime at) {
        return at == null ? null : at.toInstant(ZoneOffset.UTC).toEpochMilli();
    }
}
