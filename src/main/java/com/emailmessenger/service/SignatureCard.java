package com.emailmessenger.service;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A person's latest signature read as a contact card (docs/API.md §5.6
 * {@code members[].signature}): its plain text plus the phone numbers and
 * web links found in it. The parsing is a server-owned heuristic; clients
 * only display the result.
 */
public record SignatureCard(String text, List<Phone> phones, List<Link> links) {

    static final int MAX_PHONES = 5;
    static final int MAX_LINKS = 5;

    /** {@code label} is Mobile, Phone, Office, Direct or Fax, or null. {@code tel} is "+"? digits. */
    public record Phone(String label, String number, String tel) {}

    /** {@code url} is an absolute http(s) URL; {@code label} is it without scheme, "www." or trailing "/". */
    public record Link(String url, String label) {}

    private static final Pattern URL = Pattern.compile(
            "(?i)\\b(?:https?://|www\\.)[^\\s<>()\"']+");
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+");
    private static final Pattern PHONE = Pattern.compile("(?<![\\w+])\\+?\\(?\\d[\\d ().\\-]{5,}\\d(?![\\w])");
    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{1,2}-\\d{1,2}|\\d{1,2}[.\\-]\\d{1,2}[.\\-]\\d{2,4}");
    private static final Pattern LABEL = Pattern.compile(
            "(?i)(?<![\\p{L}])(mobile|mob|cell|cellular|whatsapp|telephone|tel|phone|ph|office|work|direct|fax|[mctpodf])"
            + "\\s*[:.]?\\s*$");

    /** The card for a sanitized signature, or null when there is no signature. */
    public static SignatureCard parse(String signatureHtml) {
        // A signature is a stack of short lines; the paragraph gaps HtmlText
        // keeps for bubbles only spread it out.
        String text = HtmlText.toPlainText(signatureHtml).replaceAll("\n{2,}", "\n");
        if (text.isEmpty()) {
            return null;
        }
        Map<String, Phone> phones = new LinkedHashMap<>();
        Map<String, Link> links = new LinkedHashMap<>();

        for (Element a : Jsoup.parseBodyFragment(signatureHtml).select("a[href]")) {
            String href = a.attr("href").trim();
            String lower = href.toLowerCase(Locale.ROOT);
            if (lower.startsWith("tel:")) {
                String number = href.substring(4).trim();
                addPhone(phones, null, a.text().isBlank() ? number : a.text().trim(), number);
            } else if (lower.startsWith("http://") || lower.startsWith("https://")) {
                addLink(links, href);
            }
        }
        for (String line : text.split("\n")) {
            Matcher url = URL.matcher(line);
            while (url.find()) {
                addLink(links, url.group());
            }
            // Blank out URLs and addresses so their digits are not read as numbers.
            String scrubbed = blank(blank(line, URL), EMAIL);
            Matcher m = PHONE.matcher(scrubbed);
            int prevEnd = 0;
            while (m.find()) {
                String number = m.group().strip();
                String label = labelBefore(scrubbed.substring(prevEnd, m.start()));
                prevEnd = m.end();
                if (looksLikePhone(number, label)) {
                    addPhone(phones, label, number, number);
                }
            }
        }
        return new SignatureCard(text,
                List.copyOf(phones.values()).subList(0, Math.min(MAX_PHONES, phones.size())),
                List.copyOf(links.values()).subList(0, Math.min(MAX_LINKS, links.size())));
    }

    private static boolean looksLikePhone(String number, String label) {
        if (DATE.matcher(number).matches()) {
            return false;
        }
        long digits = number.chars().filter(Character::isDigit).count();
        if (digits < 7 || digits > 15) {
            return false;
        }
        // Unlabeled digit runs are often postcodes or reference numbers; only
        // trust them when they are shaped like a phone number.
        int groups = number.split("[^\\d]+").length - (number.matches("^\\D.*") ? 1 : 0);
        return label != null || number.startsWith("+") || groups >= 3 || digits >= 10;
    }

    private static String labelBefore(String prefix) {
        Matcher m = LABEL.matcher(prefix);
        if (!m.find()) {
            return null;
        }
        return switch (m.group(1).toLowerCase(Locale.ROOT)) {
            case "mobile", "mob", "cell", "cellular", "whatsapp", "m", "c" -> "Mobile";
            case "office", "work", "o" -> "Office";
            case "direct", "d" -> "Direct";
            case "fax", "f" -> "Fax";
            default -> "Phone";
        };
    }

    private static void addPhone(Map<String, Phone> phones, String label, String number, String raw) {
        String digits = raw.replaceAll("\\D", "");
        if (digits.length() < 7 || digits.length() > 15) {
            return;
        }
        String tel = (raw.strip().startsWith("+") ? "+" : "") + digits;
        Phone existing = phones.get(digits);
        if (existing == null) {
            phones.put(digits, new Phone(label, number, tel));
        } else if (existing.label() == null && label != null) {
            phones.put(digits, new Phone(label, existing.number(), existing.tel()));
        }
    }

    private static void addLink(Map<String, Link> links, String raw) {
        String url = raw.replaceAll("[.,;:!?]+$", "");
        if (url.regionMatches(true, 0, "www.", 0, 4)) {
            url = "https://" + url;
        }
        String label = url.replaceFirst("(?i)^https?://", "").replaceFirst("(?i)^www\\.", "")
                .replaceAll("/+$", "");
        if (label.isEmpty() || !label.contains(".")) {
            return;
        }
        links.putIfAbsent(label.toLowerCase(Locale.ROOT), new Link(url, label));
    }

    private static String blank(String line, Pattern pattern) {
        return pattern.matcher(line).replaceAll(r -> " ".repeat(r.group().length()));
    }
}
