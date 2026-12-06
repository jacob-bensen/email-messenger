package com.emailmessenger.service;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a sanitized signature into a {@link ContactCard}. Heuristic by
 * nature, so it errs towards leaving a field empty: a missing job title is
 * harmless, a street name shown as one is not. Shared by the website's
 * signature rail and the API (docs/API.md §5.6).
 */
class SignatureParser {

    static final int MAX_PHONES = 3;
    static final int MAX_WEBSITES = 3;
    private static final int MAX_ROLE_LINE = 70;

    // A run of digits with the usual separators; the digit count is checked
    // separately so dates and postcodes are not taken for phone numbers.
    private static final Pattern PHONE = Pattern.compile("(?<![\\w@/.])\\+?\\(?\\d[\\d ().\\-\\u00a0]{5,22}\\d(?![\\w@/])");
    private static final Pattern URL = Pattern.compile(
            "(?i)(?<![@\\w.])((?:https?://)?(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,24})(/[^\\s<>\"')]*)?(?![\\w@])");
    private static final Pattern EMAIL = Pattern.compile("[\\w.+%-]+@[\\w-]+(?:\\.[\\w-]+)+");
    private static final Pattern DATE = Pattern.compile("\\d{1,4}[./-]\\d{1,2}[./-]\\d{1,4}");

    private static final Pattern MOBILE = Pattern.compile("(?i)\\b(m|mob|mobile|cell|cellphone|c)\\b\\.?\\s*[:.]?\\s*$");
    private static final Pattern FAX = Pattern.compile("(?i)\\b(f|fax)\\b\\.?\\s*[:.]?\\s*$");
    private static final Pattern WORK = Pattern.compile(
            "(?i)\\b(t|tel|telephone|p|ph|phone|o|office|w|work|d|direct|dd)\\b\\.?\\s*[:.]?\\s*$");

    private static final Pattern TITLE_WORD = Pattern.compile("(?i)\\b("
            + "ceo|cto|cfo|coo|cio|cmo|cpo|ciso|vp|svp|evp|founder|co-founder|cofounder|owner|partner|principal"
            + "|president|chair|chairman|chairwoman|director|manager|head|lead|chief|officer|engineer|developer"
            + "|designer|architect|analyst|consultant|advisor|adviser|associate|coordinator|specialist|assistant"
            + "|administrator|representative|executive|strategist|scientist|researcher|recruiter|editor|writer"
            + "|producer|attorney|lawyer|counsel|solicitor|paralegal|accountant|controller|treasurer|secretary"
            + "|professor|lecturer|teacher|nurse|physician|doctor|agent|broker|realtor|intern|supervisor"
            + "|superintendent|technician|account executive|sales|marketing|operations|product)\\b");
    private static final Pattern COMPANY_SUFFIX = Pattern.compile("(?i)\\b("
            + "inc|llc|ltd|limited|gmbh|corp|corporation|company|group|labs|ag|plc|llp|pty|sarl|srl"
            + "|holdings|ventures|partners|studio|studios|foundation|university|college|institute"
            + "|agency|consulting|technologies|systems|solutions)\\b\\.?");
    // "CTO, Acme" / "CTO | Acme" / "CTO at Acme" / "CTO @ Acme" / "CTO - Acme".
    private static final Pattern ROLE_SPLIT = Pattern.compile("\\s*(?:,|\\||•|·|\\s-\\s|\\s–\\s|\\s—\\s|\\sat\\s|\\s@\\s)\\s*");
    private static final Pattern NOISE = Pattern.compile(
            "(?i)^(--|sent from|get outlook|this (e-?mail|message)|confidential|please consider|best|regards"
            + "|kind regards|best regards|thanks|thank you|cheers|sincerely|warmly)\\b.*");

    ContactCard parse(String signatureHtml, String name, String email) {
        if (signatureHtml == null || signatureHtml.isBlank()) {
            return ContactCard.EMPTY;
        }
        String text = HtmlText.toPlainText(signatureHtml);
        List<String> lines = text.lines().map(String::strip).filter(l -> !l.isEmpty()).toList();

        List<ContactCard.Phone> phones = new ArrayList<>();
        Set<String> dials = new LinkedHashSet<>();
        Set<String> websites = new LinkedHashSet<>();

        List<String> roleLines = new ArrayList<>();
        for (String line : lines) {
            boolean contact = false;
            String withoutEmails = EMAIL.matcher(line).replaceAll(" ");
            Matcher phone = PHONE.matcher(withoutEmails);
            while (phone.find()) {
                String candidate = phone.group();
                if (DATE.matcher(candidate).matches() || digits(candidate).length() < 7
                        || digits(candidate).length() > 15) {
                    continue;
                }
                String before = withoutEmails.substring(0, phone.start());
                int cut = Math.max(before.lastIndexOf('|'), Math.max(before.lastIndexOf('·'), before.lastIndexOf('•')));
                addPhone(phones, dials, labelFor(before.substring(cut + 1)), candidate);
                contact = true;
            }
            Matcher url = URL.matcher(withoutEmails);
            while (url.find()) {
                String host = url.group(1);
                // A bare "acme.example" is only a website when nothing else on the
                // line competes with it; "Acme Inc." or "J.R. Smith" are not hosts.
                boolean schemed = host.regionMatches(true, 0, "http", 0, 4);
                boolean www = host.toLowerCase(Locale.ROOT).startsWith("www.");
                boolean bare = !schemed && !www;
                // Bare hosts must be lowercase: "J.Smith" is a name, not a site.
                if (bare && !url.group().equals(url.group().toLowerCase(Locale.ROOT))) {
                    continue;
                }
                if (schemed || www || withoutEmails.strip().equalsIgnoreCase(url.group())
                        || isSeparatedToken(withoutEmails, url.start(), url.end())) {
                    addWebsite(websites, url.group());
                    contact = true;
                }
            }
            if (!contact && !EMAIL.matcher(line).find()) {
                roleLines.add(line);
            }
        }

        // After the text, so a number written "M: …" keeps its label when it is
        // also a tel: link.
        for (Element a : Jsoup.parseBodyFragment(signatureHtml).select("a[href]")) {
            String href = a.attr("href").strip();
            String lower = href.toLowerCase(Locale.ROOT);
            if (lower.startsWith("tel:")) {
                addPhone(phones, dials, null, a.text().isBlank() ? href.substring(4) : a.text());
            } else if (lower.startsWith("http://") || lower.startsWith("https://")) {
                addWebsite(websites, href);
            }
        }

        String[] role = role(roleLines, name, email);
        return new ContactCard(role[0], role[1],
                List.copyOf(phones.subList(0, Math.min(MAX_PHONES, phones.size()))),
                websites.stream().limit(MAX_WEBSITES).toList());
    }

    /** [jobTitle, company], either null. */
    private static String[] role(List<String> lines, String name, String email) {
        String title = null;
        String company = null;
        int titleIndex = -1;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (!plausibleRoleLine(line, name, email)) {
                continue;
            }
            if (title == null && TITLE_WORD.matcher(line).find()) {
                String[] parts = ROLE_SPLIT.split(line, 2);
                if (parts.length == 2 && !parts[0].isBlank() && !parts[1].isBlank()) {
                    boolean firstIsTitle = TITLE_WORD.matcher(parts[0]).find()
                            && !COMPANY_SUFFIX.matcher(parts[0]).find();
                    title = clean(firstIsTitle ? parts[0] : parts[1]);
                    String other = clean(firstIsTitle ? parts[1] : parts[0]);
                    if (company == null && plausibleCompany(other)) {
                        company = other;
                    }
                } else {
                    title = clean(line);
                }
                titleIndex = i;
            } else if (company == null && COMPANY_SUFFIX.matcher(line).find() && !TITLE_WORD.matcher(line).find()) {
                company = clean(line);
            }
        }
        // "Head of Engineering" on one line and the employer alone on the next.
        if (company == null && titleIndex >= 0 && titleIndex + 1 < lines.size()) {
            String next = lines.get(titleIndex + 1);
            if (plausibleRoleLine(next, name, email) && plausibleCompany(next) && !TITLE_WORD.matcher(next).find()) {
                company = clean(next);
            }
        }
        return new String[] {title, company};
    }

    private static boolean plausibleRoleLine(String line, String name, String email) {
        if (line.length() > MAX_ROLE_LINE || NOISE.matcher(line).matches()) {
            return false;
        }
        if (name != null && line.equalsIgnoreCase(name.strip())) {
            return false;
        }
        return email == null || !line.equalsIgnoreCase(email.strip());
    }

    private static boolean plausibleCompany(String text) {
        if (text.isBlank() || text.split("\\s+").length > 6) {
            return false;
        }
        // Addresses carry digits ("1 Infinite Loop"); sentences end in a period.
        return COMPANY_SUFFIX.matcher(text).find()
                || (text.chars().noneMatch(Character::isDigit) && !text.endsWith("."));
    }

    private static String clean(String s) {
        return s.strip().replaceAll("^[\\-–—|•·,:]+\\s*|\\s*[\\-–—|•·,:]+$", "").strip();
    }

    private static boolean isSeparatedToken(String line, int start, int end) {
        String before = line.substring(0, start).stripTrailing();
        String after = line.substring(end).stripLeading();
        return (before.isEmpty() || before.endsWith("|") || before.endsWith("·") || before.endsWith("•")
                || before.endsWith(":"))
                && (after.isEmpty() || after.startsWith("|") || after.startsWith("·") || after.startsWith("•"));
    }

    private static String labelFor(String prefix) {
        String p = prefix.strip();
        if (MOBILE.matcher(p).find()) {
            return "mobile";
        }
        if (FAX.matcher(p).find()) {
            return "fax";
        }
        if (WORK.matcher(p).find()) {
            return "work";
        }
        return null;
    }

    private static void addPhone(List<ContactCard.Phone> phones, Set<String> dials, String label, String raw) {
        String number = raw.replace('\u00a0', ' ').strip();
        String dial = (number.startsWith("+") ? "+" : "") + digits(number);
        if (digits(number).length() < 7 || !dials.add(digits(number))) {
            return;
        }
        phones.add(new ContactCard.Phone(label, number, dial));
    }

    private static void addWebsite(Set<String> websites, String raw) {
        String url = raw.replaceAll("[.,;:]+$", "");
        if (!url.regionMatches(true, 0, "http://", 0, 7) && !url.regionMatches(true, 0, "https://", 0, 8)) {
            url = "https://" + url;
        }
        String normalized = url.replaceFirst("(?i)^https?://", "").replaceFirst("/$", "").toLowerCase(Locale.ROOT);
        for (String existing : websites) {
            String e = existing.replaceFirst("(?i)^https?://", "").replaceFirst("/$", "").toLowerCase(Locale.ROOT);
            if (e.equals(normalized)) {
                return;
            }
        }
        websites.add(url);
    }

    private static String digits(String s) {
        return s.replaceAll("\\D", "");
    }
}
