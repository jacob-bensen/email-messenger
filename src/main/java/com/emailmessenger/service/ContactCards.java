package com.emailmessenger.service;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses a sanitized signature into a {@link ContactCard}. Heuristic and
 * deliberately conservative: a wrong job title on someone's card is worse
 * than none, so title and company stay null unless a keyword or a clear
 * layout backs them.
 */
public final class ContactCards {

    static final int MAX_PHONES = 3;
    static final int MAX_LINKS = 3;
    static final int MAX_LINES = 12;

    // Digits with the separators people put in phone numbers; the digit
    // count is checked afterwards (7–15, the E.164 maximum).
    private static final Pattern PHONE = Pattern.compile(
            "(?<![\\w+])(\\+?\\(?\\d[\\d ().\\-/\\u00a0]{5,}\\d)(?![\\w])");
    private static final Pattern DATE = Pattern.compile(
            "\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2}|\\d{1,2}[-/.]\\d{1,2}[-/.]\\d{2,4}");
    private static final Pattern URL = Pattern.compile("(?i)\\bhttps?://[^\\s<>\"]+");
    private static final Pattern EMAIL = Pattern.compile("[^\\s<>\"]+@[^\\s<>\"]+");
    private static final Pattern BARE_DOMAIN = Pattern.compile(
            "(?i)(?<![\\w.@/-])((?:www\\.)?[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)*"
            + "\\.([a-z]{2,24}))(/[^\\s<>\"]*)?");
    // Bare text needs a "www." prefix or one of these endings, so a name like
    // "St.James" is not taken for a website.
    private static final Set<String> TLDS = Set.of(
            "com", "org", "net", "io", "co", "ai", "dev", "app", "edu", "gov", "info", "biz", "me",
            "tech", "uk", "de", "fr", "eu", "us", "ca", "au", "nz", "nl", "be", "se", "no", "dk",
            "fi", "ch", "at", "es", "it", "ie", "pt", "pl", "jp", "in", "br", "studio", "design");
    private static final Pattern SIGN_OFF = Pattern.compile(
            "(?i)^(best|thanks|thank you|many thanks|regards|kind regards|best regards|warm regards|"
            + "cheers|sincerely|all the best|sent from|get outlook)\\b.*");
    private static final Pattern RULE = Pattern.compile("^[-_=*~—–]+$");
    private static final Pattern TITLE_WORDS = Pattern.compile(
            "(?i)\\b(ceo|cto|cfo|coo|cio|cmo|cpo|vp|svp|evp|founder|co-founder|cofounder|president|"
            + "director|manager|head|lead|chief|officer|engineer|developer|designer|architect|"
            + "analyst|consultant|partner|principal|owner|coordinator|specialist|associate|"
            + "assistant|administrator|advisor|adviser|professor|lecturer|researcher|scientist|"
            + "attorney|counsel|lawyer|solicitor|accountant|recruiter|editor|producer|"
            + "representative|executive|supervisor|secretary|treasurer|intern|strategist)\\b");
    private static final Pattern COMPANY_SUFFIX = Pattern.compile(
            "(?i)\\b(inc|ltd|llc|llp|gmbh|corp|corporation|plc|ag|bv|b\\.v|pty|limited|sarl|s\\.a|oy|ab)\\b\\.?$");
    // "Title at Company" and pipes are unambiguous; a comma or dash also
    // separates departments ("VP, Engineering"), so those split only when the
    // right side carries a company suffix.
    private static final String[] SEPARATORS = {" | ", " · ", " • ", " at ", " @ "};
    private static final String[] WEAK_SEPARATORS = {", ", " — ", " – ", " - "};

    private ContactCards() {}

    /**
     * The card for a signature, or null when {@code signatureHtml} is blank.
     * {@code displayName} and {@code email} identify the person, so their
     * own name line is not mistaken for a title or company.
     */
    public static ContactCard parse(String signatureHtml, String displayName, String email) {
        if (signatureHtml == null || signatureHtml.isBlank()) {
            return null;
        }
        List<String> lines = new ArrayList<>();
        for (String line : HtmlText.toPlainText(signatureHtml).split("\n")) {
            String trimmed = line.strip();
            if (!trimmed.isEmpty() && !RULE.matcher(trimmed).matches()) {
                lines.add(trimmed);
            }
        }
        if (lines.isEmpty()) {
            return null;
        }
        List<ContactCard.Phone> phones = phones(lines);
        List<String> links = links(signatureHtml, lines);

        List<Integer> candidates = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            if (isDescriptive(lines.get(i), displayName, email)) {
                candidates.add(i);
            }
        }
        String title = null;
        String company = null;
        int titleLine = -1;
        for (int i : candidates) {
            String line = lines.get(i);
            if (!TITLE_WORDS.matcher(line).find()) {
                continue;
            }
            titleLine = i;
            title = line;
            String[] split = split(line);
            if (split != null) {
                title = split[0];
                company = split[1];
            }
            break;
        }
        if (company == null) {
            for (int i : candidates) {
                if (i != titleLine && COMPANY_SUFFIX.matcher(lines.get(i)).find()) {
                    company = lines.get(i);
                    break;
                }
            }
        }
        if (company == null && titleLine >= 0 && candidates.contains(titleLine + 1)) {
            String next = lines.get(titleLine + 1);
            if (!TITLE_WORDS.matcher(next).find() && !next.matches(".*\\d.*") && next.length() <= 60) {
                company = next;
            }
        }
        return new ContactCard(title, company, phones, links,
                List.copyOf(lines.subList(0, Math.min(lines.size(), MAX_LINES))));
    }

    private static String[] split(String line) {
        for (String sep : SEPARATORS) {
            String[] parts = splitAt(line, sep);
            if (parts != null) {
                return parts;
            }
        }
        for (String sep : WEAK_SEPARATORS) {
            String[] parts = splitAt(line, sep);
            if (parts != null && COMPANY_SUFFIX.matcher(parts[1]).find()) {
                return parts;
            }
        }
        return null;
    }

    private static String[] splitAt(String line, String sep) {
        int at = line.indexOf(sep);
        if (at <= 0) {
            return null;
        }
        String left = line.substring(0, at).strip();
        String right = line.substring(at + sep.length()).strip();
        return TITLE_WORDS.matcher(left).find() && !right.isEmpty() ? new String[] {left, right} : null;
    }

    /** A line that may be a title or company: not contact data, a name, or a sign-off. */
    private static boolean isDescriptive(String line, String displayName, String email) {
        if (line.length() > 80 || line.contains("@") || SIGN_OFF.matcher(line).matches()) {
            return false;
        }
        if (equalsIgnoreCase(line, displayName) || equalsIgnoreCase(line, email)) {
            return false;
        }
        return !hasPhone(line) && !URL.matcher(line).find() && bareDomains(line).isEmpty();
    }

    private static boolean equalsIgnoreCase(String line, String other) {
        return other != null && line.equalsIgnoreCase(other.strip());
    }

    private static boolean hasPhone(String line) {
        Matcher m = PHONE.matcher(line);
        while (m.find()) {
            if (isPhone(m.group(1))) {
                return true;
            }
        }
        return false;
    }

    private static List<ContactCard.Phone> phones(List<String> lines) {
        Map<String, ContactCard.Phone> byDigits = new LinkedHashMap<>();
        for (String line : lines) {
            Matcher m = PHONE.matcher(line);
            while (m.find() && byDigits.size() < MAX_PHONES) {
                String display = m.group(1).replace('\u00a0', ' ').strip();
                if (!isPhone(display)) {
                    continue;
                }
                String digits = display.replaceAll("\\D", "");
                String uri = "tel:" + (display.startsWith("+") ? "+" : "") + digits;
                byDigits.putIfAbsent(digits, new ContactCard.Phone(display, uri));
            }
        }
        return List.copyOf(byDigits.values());
    }

    private static boolean isPhone(String candidate) {
        String trimmed = candidate.strip();
        if (DATE.matcher(trimmed).matches()) {
            return false;
        }
        int digits = trimmed.replaceAll("\\D", "").length();
        return digits >= 7 && digits <= 15;
    }

    private static List<String> links(String signatureHtml, List<String> lines) {
        Map<String, String> byKey = new LinkedHashMap<>();
        for (Element a : Jsoup.parseBodyFragment(signatureHtml).select("a[href]")) {
            String href = a.attr("href").strip();
            if (href.regionMatches(true, 0, "http://", 0, 7) || href.regionMatches(true, 0, "https://", 0, 8)) {
                addLink(byKey, href);
            }
        }
        for (String line : lines) {
            Matcher url = URL.matcher(line);
            while (url.find()) {
                addLink(byKey, url.group());
            }
            for (String domain : bareDomains(line)) {
                addLink(byKey, "https://" + domain);
            }
        }
        return byKey.values().stream().limit(MAX_LINKS).toList();
    }

    private static void addLink(Map<String, String> byKey, String link) {
        String cleaned = link.replaceAll("[.,;:!?)\\]]+$", "");
        String key = cleaned.toLowerCase(Locale.ROOT)
                .replaceFirst("^https?://", "").replaceFirst("^www\\.", "").replaceFirst("/$", "");
        byKey.putIfAbsent(key, cleaned);
    }

    /** Bare website text ("www.acme.com", "acme.io/team"), skipping URLs and email addresses. */
    private static List<String> bareDomains(String line) {
        String rest = URL.matcher(EMAIL.matcher(line).replaceAll(" ")).replaceAll(" ");
        List<String> out = new ArrayList<>();
        Matcher m = BARE_DOMAIN.matcher(rest);
        while (m.find()) {
            String host = m.group(1).toLowerCase(Locale.ROOT);
            String tld = m.group(2).toLowerCase(Locale.ROOT);
            if (host.startsWith("www.") || TLDS.contains(tld)) {
                out.add(m.group(1) + (m.group(3) == null ? "" : m.group(3)));
            }
        }
        return out;
    }
}
