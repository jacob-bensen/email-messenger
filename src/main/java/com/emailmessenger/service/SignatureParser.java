package com.emailmessenger.service;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a signature (sanitized HTML, as {@link EmailBodyCleaner} lifts it)
 * into a {@link SignatureCard}: phone numbers, web sites, and a job title and
 * company from the short lines left over. Heuristic by nature — the card
 * always keeps the full text, so a miss only loses the shortcut.
 */
public final class SignatureParser {

    static final int MAX_PHONES = 4;
    static final int MAX_SITES = 5;
    private static final int MAX_ROLE_LINE = 60;

    // A run of digits with the usual separators; digit count is checked after.
    private static final Pattern PHONE = Pattern.compile(
            "(?<![\\w+])(\\+?\\(?\\d[\\d ().\\-/]{5,}\\d)(?![\\w])");
    private static final Pattern PHONE_LABEL = Pattern.compile(
            "(?i)\\b(tel|telephone|phone|ph|mobile|mob|cell|office|direct|work|main|fax|"
                    + "t|m|p|o|d|f|w)\\s*[:.]?\\s*$");
    private static final Pattern ISO_DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern URL = Pattern.compile(
            "(?i)\\b(https?://[^\\s<>\"]+|www\\.[^\\s<>\"]+)");
    private static final Pattern EMAIL = Pattern.compile("[^\\s@]+@[^\\s@]+\\.[^\\s@]+");
    private static final Pattern ROLE_SEPARATOR = Pattern.compile("\\s+(?:\\||at|@|–|—|-|·|•)\\s+|,\\s+");
    private static final Pattern COMPANY_SUFFIX = Pattern.compile(
            "(?i).*\\b(ltd|limited|inc|llc|llp|gmbh|corp|corporation|co|plc|ag|bv|sa|sas|srl|pty|"
                    + "company|group|partners|labs)\\.?$");
    private static final Pattern ROLE_WORD = Pattern.compile(
            "(?i)\\b(manager|director|engineer|founder|ceo|cto|cfo|coo|vp|president|head|lead|"
                    + "officer|partner|consultant|designer|developer|analyst|associate|assistant|"
                    + "specialist|coordinator|chief|senior|principal|team|department|sales|support)\\b");
    private static final Pattern CLOSING = Pattern.compile(
            "(?i)^(best|thanks|thank you|cheers|regards|kind regards|best regards|warm regards|"
                    + "sincerely|yours|all the best|sent from .*|get outlook for .*)[,!.]?$");

    private SignatureParser() {}

    /** The card for {@code signatureHtml}, or empty when there is no signature text. */
    public static Optional<SignatureCard> parse(String signatureHtml, String displayName, String email) {
        String text = HtmlText.toPlainText(signatureHtml);
        if (text.isBlank()) {
            return Optional.empty();
        }
        Map<String, SignatureCard.Phone> phones = new LinkedHashMap<>();
        Map<String, String> sites = new LinkedHashMap<>();
        collectLinks(signatureHtml, phones, sites);

        List<String> roleLines = new ArrayList<>();
        String[] lines = text.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].strip();
            boolean contact = collectPhones(line, phones) | collectSites(line, sites);
            if (!contact && isRoleCandidate(line, displayName, email)
                    && !(i == 0 && isBlank(displayName) && looksLikeName(line))) {
                roleLines.add(line);
            }
        }

        String title = null;
        String company = null;
        if (!roleLines.isEmpty()) {
            // "Ada · CTO · Acme" → drop the name part, then title and company.
            List<String> parts = nonNameParts(roleLines.get(0), displayName);
            String first = parts.get(0);
            if (parts.size() >= 2) {
                title = parts.get(0);
                company = parts.get(1);
            } else if (COMPANY_SUFFIX.matcher(first).matches()) {
                company = first;
            } else {
                title = first;
                if (roleLines.size() > 1) {
                    company = roleLines.get(1);
                }
            }
        }
        return Optional.of(new SignatureCard(text, title, company,
                phones.values().stream().limit(MAX_PHONES).toList(),
                sites.values().stream().limit(MAX_SITES).toList()));
    }

    /**
     * The person's name a signature opens with ("Ada Lovelace | CTO"), or empty.
     * Only a name that fits {@code email}'s local part counts, so a company, a
     * slogan or somebody signing a shared address (info@) never names a contact.
     */
    public static Optional<String> nameIn(String signatureHtml, String email) {
        for (String raw : HtmlText.toPlainText(signatureHtml).split("\n")) {
            String line = raw.strip();
            if (line.isEmpty() || line.equals("--") || CLOSING.matcher(line).matches()) {
                continue;
            }
            String first = ROLE_SEPARATOR.split(line)[0].strip();
            return first.length() <= MAX_ROLE_LINE && looksLikeName(first) && fitsAddress(first, localPart(email))
                    ? Optional.of(first) : Optional.empty();
        }
        return Optional.empty();
    }

    /** "ada", "alovelace", "ada.l" and "al" all fit "Ada Lovelace". */
    private static boolean fitsAddress(String name, String localPart) {
        String local = lettersOf(localPart);
        if (local.length() < 2) {
            return false;
        }
        StringBuilder initials = new StringBuilder();
        for (String word : name.split("\\s+")) {
            String w = lettersOf(word);
            if (w.length() >= 3 && local.contains(w)) {
                return true;
            }
            if (!w.isEmpty()) {
                initials.append(w.charAt(0));
            }
        }
        return local.contentEquals(initials);
    }

    private static String lettersOf(String s) {
        return s == null ? "" : Normalizer.normalize(s, Normalizer.Form.NFD)
                .toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}]", "");
    }

    private static void collectLinks(String html, Map<String, SignatureCard.Phone> phones,
                                     Map<String, String> sites) {
        for (Element a : Jsoup.parseBodyFragment(html).select("a[href]")) {
            String href = a.attr("href").strip();
            String lower = href.toLowerCase(Locale.ROOT);
            if (lower.startsWith("tel:")) {
                String shown = a.text().strip();
                addPhone(phones, null, isPhone(shown) ? shown : href.substring(4));
            } else if (lower.startsWith("http://") || lower.startsWith("https://")) {
                addSite(sites, href);
            }
        }
    }

    private static boolean collectPhones(String line, Map<String, SignatureCard.Phone> phones) {
        boolean found = false;
        Matcher m = PHONE.matcher(line);
        while (m.find()) {
            String number = m.group(1).strip();
            if (!isPhone(number)) {
                continue;
            }
            Matcher label = PHONE_LABEL.matcher(line.substring(0, m.start()));
            addPhone(phones, label.find() ? capitalize(label.group(1)) : null, number);
            found = true;
        }
        return found;
    }

    private static boolean isPhone(String number) {
        long digits = number.chars().filter(Character::isDigit).count();
        return digits >= 7 && digits <= 15 && !ISO_DATE.matcher(number).matches();
    }

    private static void addPhone(Map<String, SignatureCard.Phone> phones, String label, String number) {
        String tel = (number.startsWith("+") ? "+" : "") + number.replaceAll("\\D", "");
        if (tel.replace("+", "").length() < 7) {
            return;
        }
        SignatureCard.Phone existing = phones.get(tel);
        if (existing == null || (existing.label() == null && label != null)) {
            phones.put(tel, new SignatureCard.Phone(label, number, tel));
        }
    }

    private static boolean collectSites(String line, Map<String, String> sites) {
        boolean found = false;
        Matcher m = URL.matcher(line);
        while (m.find()) {
            String url = m.group(1).replaceAll("[).,;:!?]+$", "");
            addSite(sites, url.toLowerCase(Locale.ROOT).startsWith("www.") ? "https://" + url : url);
            found = true;
        }
        return found || EMAIL.matcher(line).find();
    }

    private static void addSite(Map<String, String> sites, String url) {
        String key = url.toLowerCase(Locale.ROOT).replaceFirst("^https?://", "").replaceFirst("/+$", "");
        sites.putIfAbsent(key, url);
    }

    private static boolean isRoleCandidate(String line, String displayName, String email) {
        if (line.isEmpty() || line.length() > MAX_ROLE_LINE || line.equals("--")
                || line.chars().noneMatch(Character::isLetter)
                || line.chars().filter(Character::isDigit).count() >= 3
                || CLOSING.matcher(line).matches()) {
            return false;
        }
        String norm = comparable(line);
        return !nonNameParts(line, displayName).isEmpty() && !norm.equals(comparable(localPart(email)))
                && !norm.equals(comparable(email));
    }

    private static List<String> nonNameParts(String line, String displayName) {
        List<String> parts = new ArrayList<>();
        for (String part : ROLE_SEPARATOR.split(line)) {
            if (!part.isBlank() && !isName(part.strip(), displayName)) {
                parts.add(part.strip());
            }
        }
        return parts;
    }

    // Containment catches "Ada Lovelace, PhD" and a bare "Ada"; short names only match exactly.
    private static boolean isName(String text, String displayName) {
        if (isBlank(displayName)) {
            return false;
        }
        String norm = comparable(text);
        String name = comparable(displayName);
        return norm.equals(name) || (name.length() >= 4 && norm.contains(name))
                || (norm.length() >= 3 && name.startsWith(norm));
    }

    /** "Ada Lovelace", "Ada K. Lovelace": two to four capitalized words, no job words. */
    private static boolean looksLikeName(String line) {
        String[] words = line.split("\\s+");
        if (words.length < 2 || words.length > 4 || ROLE_WORD.matcher(line).find()) {
            return false;
        }
        for (String w : words) {
            if (!w.matches("\\p{Lu}[\\p{L}'.\\-]*")) {
                return false;
            }
        }
        return true;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String localPart(String email) {
        if (email == null) {
            return null;
        }
        int at = email.indexOf('@');
        return at < 0 ? email : email.substring(0, at);
    }

    private static String comparable(String s) {
        return s == null ? "\u0000" : s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}@.]", "");
    }

    private static String capitalize(String label) {
        String lower = label.toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "t", "tel", "telephone", "ph", "p" -> "Phone";
            case "m", "mob", "cell" -> "Mobile";
            case "o" -> "Office";
            case "d" -> "Direct";
            case "f" -> "Fax";
            case "w" -> "Work";
            default -> Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
        };
    }
}
