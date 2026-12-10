package com.emailmessenger.service;

import com.emailmessenger.domain.Attachment;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.NodeTraversor;
import org.jsoup.select.NodeVisitor;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The files and links shared in one conversation, newest first (docs/API.md
 * §5.26): the website's signature rail lists them and the API returns them,
 * both from the same {@link ChatConversation}. Links are read from the bubble
 * HTML, which already has quoted replies and signatures removed.
 */
public record SharedContent(List<SharedFile> files, int fileCount, List<SharedLink> links, int linkCount) {

    public static final int MAX_ITEMS = 200;
    static final int MAX_URL_LENGTH = 2048;
    static final int MAX_TEXT_LENGTH = 200;

    private static final Pattern BARE_URL = Pattern.compile("(?i)\\b(?:https?://|www\\.)[^\\s<>\"]+");
    private static final String TRAILING = ".,;:!?'\"";

    public record SharedFile(Long id, String filename, String mimeType, Long sizeBytes, boolean downloadable,
                             Long messageId, LocalDateTime sentAt, boolean outbound, SenderView sender) {

        public boolean image() {
            return mimeType != null && mimeType.toLowerCase(Locale.ROOT).startsWith("image/");
        }

        /** "You", else the sender's name, else their address. */
        public String from() {
            return SharedContent.from(outbound, sender);
        }

        public Long sentAtEpochMilli() {
            return sentAt == null ? null : sentAt.toInstant(ZoneOffset.UTC).toEpochMilli();
        }
    }

    public record SharedLink(String url, String text, Long messageId, LocalDateTime sentAt, boolean outbound,
                             SenderView sender) {

        /** The URL without its scheme and trailing slash, for compact display. */
        public String display() {
            return withoutScheme(url);
        }

        /** "You", else the sender's name, else their address. */
        public String from() {
            return SharedContent.from(outbound, sender);
        }

        public Long sentAtEpochMilli() {
            return sentAt == null ? null : sentAt.toInstant(ZoneOffset.UTC).toEpochMilli();
        }
    }

    private static String from(boolean outbound, SenderView sender) {
        if (outbound) {
            return "You";
        }
        String name = sender.displayName();
        return name == null || name.isBlank() ? sender.email() : name;
    }

    public boolean isEmpty() {
        return fileCount == 0 && linkCount == 0;
    }

    public static SharedContent of(ChatConversation chat) {
        List<SharedFile> files = new ArrayList<>();
        Map<String, SharedLink> links = new LinkedHashMap<>();
        List<SenderBubbleRun> runs = chat.runs();
        for (int r = runs.size() - 1; r >= 0; r--) {
            SenderBubbleRun run = runs.get(r);
            List<BubbleMessage> messages = run.messages();
            for (int m = messages.size() - 1; m >= 0; m--) {
                BubbleMessage message = messages.get(m);
                for (Attachment a : message.attachments()) {
                    files.add(new SharedFile(a.getId(), a.getFilename(), a.getMimeType(), a.getSizeBytes(),
                            a.isContentStored(), message.messageId(), message.sentAt(), run.outbound(),
                            run.sender()));
                }
                for (Found found : linksIn(message.bodyHtml())) {
                    links.putIfAbsent(found.url(), new SharedLink(found.url(), found.text(),
                            message.messageId(), message.sentAt(), run.outbound(), run.sender()));
                }
            }
        }
        List<SharedLink> linkList = new ArrayList<>(links.values());
        return new SharedContent(
                List.copyOf(files.subList(0, Math.min(MAX_ITEMS, files.size()))), files.size(),
                List.copyOf(linkList.subList(0, Math.min(MAX_ITEMS, linkList.size()))), linkList.size());
    }

    record Found(String url, String text) {}

    /** The links of one sanitized bubble body, in the order they appear. */
    static List<Found> linksIn(String html) {
        if (html == null || html.isBlank()) {
            return List.of();
        }
        List<Found> found = new ArrayList<>();
        NodeTraversor.traverse(new NodeVisitor() {
            @Override
            public void head(Node node, int depth) {
                if (node instanceof Element el && el.normalName().equals("a")) {
                    String url = el.attr("href").trim();
                    if (isWeb(url) && url.length() <= MAX_URL_LENGTH) {
                        found.add(new Found(url, label(el.text(), url)));
                    }
                } else if (node instanceof TextNode text
                        && !(text.parent() instanceof Element parent && parent.closest("a") != null)) {
                    bareUrls(text.getWholeText(), found);
                }
            }

            @Override
            public void tail(Node node, int depth) {}
        }, Jsoup.parseBodyFragment(html).body());
        return found;
    }

    private static void bareUrls(String text, List<Found> found) {
        Matcher matcher = BARE_URL.matcher(text);
        while (matcher.find()) {
            String url = trimTail(matcher.group());
            if (url.toLowerCase(Locale.ROOT).startsWith("www.")) {
                url = "https://" + url;
            }
            if (url.length() <= MAX_URL_LENGTH && !withoutScheme(url).isEmpty()) {
                found.add(new Found(url, null));
            }
        }
    }

    /** Drops sentence punctuation and unbalanced closing brackets from a bare URL's end. */
    static String trimTail(String url) {
        String s = url;
        boolean changed = true;
        while (changed && !s.isEmpty()) {
            changed = false;
            char last = s.charAt(s.length() - 1);
            if (TRAILING.indexOf(last) >= 0) {
                s = s.substring(0, s.length() - 1);
                changed = true;
            } else if (last == ')' || last == ']' || last == '}') {
                char open = last == ')' ? '(' : last == ']' ? '[' : '{';
                if (count(s, open) < count(s, last)) {
                    s = s.substring(0, s.length() - 1);
                    changed = true;
                }
            }
        }
        return s;
    }

    private static long count(String s, char c) {
        return s.chars().filter(ch -> ch == c).count();
    }

    private static boolean isWeb(String url) {
        String lower = url.toLowerCase(Locale.ROOT);
        return (lower.startsWith("http://") || lower.startsWith("https://")) && !withoutScheme(url).isEmpty();
    }

    /** The anchor text when it says something other than the URL itself. */
    private static String label(String text, String url) {
        String t = text == null ? "" : text.strip();
        if (t.isEmpty() || withoutScheme(t).equalsIgnoreCase(withoutScheme(url))) {
            return null;
        }
        return t.length() > MAX_TEXT_LENGTH ? t.substring(0, MAX_TEXT_LENGTH) : t;
    }

    private static String withoutScheme(String url) {
        String s = url.replaceFirst("(?i)^https?://", "");
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }
}
