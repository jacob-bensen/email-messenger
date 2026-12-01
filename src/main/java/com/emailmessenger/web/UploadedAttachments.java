package com.emailmessenger.web;

import com.emailmessenger.service.OutgoingAttachment;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Converts uploaded files for {@link ChatSendService}, for both the website's
 * compose boxes and the API's multipart sends (docs/API.md §5.8.2), so both
 * name and skip files by one rule.
 */
public final class UploadedAttachments {

    private UploadedAttachments() {
    }

    /** Empty parts are skipped; see {@link #filename} for names. */
    public static List<OutgoingAttachment> from(List<MultipartFile> files) {
        if (files == null) {
            return List.of();
        }
        List<OutgoingAttachment> out = new ArrayList<>();
        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) {
                continue;
            }
            String name = filename(file.getOriginalFilename());
            try {
                out.add(new OutgoingAttachment(name, file.getContentType(), file.getBytes()));
            } catch (IOException e) {
                throw new UncheckedIOException("Could not read uploaded attachment", e);
            }
        }
        return out;
    }

    /**
     * The last path segment only (browsers and apps may send {@code C:\\x\\a.pdf} or
     * {@code ../a.pdf}); {@code attachment} when nothing is left.
     */
    static String filename(String original) {
        String name = original == null ? null : StringUtils.getFilename(StringUtils.cleanPath(original));
        return name == null || name.isBlank() || name.equals("..") ? "attachment" : name.strip();
    }
}
