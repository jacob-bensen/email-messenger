package com.emailmessenger.service;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The reachable bits of a signature — phone numbers and web links — lifted
 * out so clients can make them tappable (docs/API.md §5.6
 * {@code members[].signature}). Deliberately conservative: a signature is
 * free text, so anything ambiguous (titles, companies, addresses) stays in
 * the text and is not guessed at.
 */
public record SignatureContact(List<Phone> phones, List<Link> links) {

    public static final SignatureContact EMPTY = new SignatureContact(List.of(), List.of());

    static final int MAX_ITEMS = 5;

    /** {@code display} as written; {@code tel} is digits with an optional leading "+". */
    public record Phone(String display, String tel) {}

    /** {@code label} is the URL without its scheme, "www." or a bare trailing "/". */
    public record Link(String url, String label) {

        static Link of(String url) {
            String label = url.replaceFirst("(?i)^https?://", "").replaceFirst("(?i)^www\\.", "");
            return new Link(url, label.endsWith("/") ? label.substring(0, label.length() - 1) : label);
        }
    }

    // A run of digits with the separators people use in phone numbers. The
    // look-arounds keep it from starting or ending inside a longer token
    // (an order number, a URL path, a date's year).
    private static final Pattern PHONE = Pattern.compile(
            "(?<![\\w+/.-])(\\+?\\(?\\d[\\d ().\\- ]{5,22}\\d)(?![\\w/-]|\\.\\d)");
    private static final Pattern ISO_DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern BARE_URL = Pattern.compile(
            "(?i)\\b(?:https?://|www\\.)[^\\s<>\"'()]+");
    private static final String TRAILING_PUNCT = ".,;:!?";

    public boolean isEmpty() {
        return phones.isEmpty() && links.isEmpty();
    }

    /** Parses sanitized signature HTML (as {@link ChatMember#signatureHtml()} holds it). */
    public static SignatureContact parse(String signatureHtml) {
        if (signatureHtml == null || signatureHtml.isBlank()) {
            return EMPTY;
        }
        String text = HtmlText.toPlainText(signatureHtml);
        Set<String> links = new LinkedHashSet<>();
        for (Element a : Jsoup.parseBodyFragment(signatureHtml).select("a[href]")) {
            addLink(links, a.attr("href"));
        }
        Matcher url = BARE_URL.matcher(text);
        while (url.find()) {
            addLink(links, url.group());
        }
        return new SignatureContact(phonesIn(stripUrls(text)),
                cap(links.stream().map(Link::of).toList()));
    }

    private static List<Phone> phonesIn(String text) {
        Map<String, Phone> byTel = new LinkedHashMap<>();
        Matcher m = PHONE.matcher(text);
        while (m.find()) {
            String display = m.group(1).replace(' ', ' ').trim();
            if (ISO_DATE.matcher(display).find() || !balanced(display)) {
                continue;
            }
            String digits = display.replaceAll("\\D", "");
            if (digits.length() < 7 || digits.length() > 15) {
                continue;
            }
            String tel = (display.startsWith("+") ? "+" : "") + digits;
            byTel.putIfAbsent(tel, new Phone(display, tel));
        }
        return cap(new ArrayList<>(byTel.values()));
    }

    private static boolean balanced(String s) {
        long open = s.chars().filter(c -> c == '(').count();
        return open == s.chars().filter(c -> c == ')').count();
    }

    private static String stripUrls(String text) {
        return BARE_URL.matcher(text).replaceAll(" ");
    }

    private static void addLink(Set<String> links, String raw) {
        String link = raw == null ? "" : raw.trim();
        while (!link.isEmpty() && TRAILING_PUNCT.indexOf(link.charAt(link.length() - 1)) >= 0) {
            link = link.substring(0, link.length() - 1);
        }
        String lower = link.toLowerCase(Locale.ROOT);
        if (lower.startsWith("www.")) {
            link = "https://" + link;
        } else if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return; // mailto:, tel:, relative and anything else are not web links
        }
        if (link.length() > "https://".length() + 3) {
            links.add(link);
        }
    }

    private static <T> List<T> cap(List<T> items) {
        return List.copyOf(items.size() > MAX_ITEMS ? items.subList(0, MAX_ITEMS) : items);
    }
}
