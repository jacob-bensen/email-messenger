package com.emailmessenger.service;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.util.regex.Pattern;

/**
 * Pictures in a sanitized mail body. Loading one tells the sender's server
 * that, when and from where the message was opened, so unless they are allowed
 * their address moves from {@code src} to {@link #BLOCKED} (docs/API.md §5.6
 * {@code bodyHtml}). Invisible tracking pixels are always removed.
 */
final class RemotePictures {

    /** Never in mail itself: the sanitizer drops data attributes. */
    static final String BLOCKED = "data-remote-src";

    private static final Pattern WAITING = Pattern.compile("<img[^>]* " + BLOCKED + "=\"");
    private static final int PIXEL_MAX = 3;

    private RemotePictures() {}

    static String prepare(String html, boolean allowed) {
        if (html == null || !html.contains("<img")) {
            return html;
        }
        Document doc = Jsoup.parseBodyFragment(html);
        doc.outputSettings().prettyPrint(false);
        for (Element img : doc.select("img")) {
            // No address: an inline picture (cid:), which is among the attachments.
            if (img.attr("src").isBlank() || isPixel(img)) {
                img.remove();
                continue;
            }
            img.attr("referrerpolicy", "no-referrer");
            if (!allowed) {
                img.attr(BLOCKED, img.attr("src"));
                img.removeAttr("src");
            }
        }
        return doc.body().html();
    }

    static boolean blockedIn(String html) {
        return html != null && WAITING.matcher(html).find();
    }

    private static boolean isPixel(Element img) {
        return tiny(img.attr("width")) || tiny(img.attr("height"));
    }

    private static boolean tiny(String size) {
        String digits = size.strip().replaceFirst("px$", "");
        return digits.matches("\\d{1,2}") && Integer.parseInt(digits) <= PIXEL_MAX;
    }
}
