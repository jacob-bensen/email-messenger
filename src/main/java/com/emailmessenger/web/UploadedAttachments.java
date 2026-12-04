package com.emailmessenger.web;

import com.emailmessenger.service.OutgoingAttachment;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Uploaded files → {@link OutgoingAttachment}s, shared by the website's compose
 * boxes and the API's multipart sends (docs/API.md §5.8.2) so both name and
 * skip files the same way.
 */
public final class UploadedAttachments {

    private UploadedAttachments() {}

    /** Empty parts are skipped: a browser submits one for an untouched file input. */
    public static List<OutgoingAttachment> from(MultipartFile[] files) {
        if (files == null) {
            return List.of();
        }
        List<OutgoingAttachment> out = new ArrayList<>();
        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) {
                continue;
            }
            try {
                out.add(new OutgoingAttachment(filename(file.getOriginalFilename()),
                        file.getContentType(), file.getBytes()));
            } catch (IOException e) {
                throw new UncheckedIOException("Could not read uploaded attachment", e);
            }
        }
        return out;
    }

    /** Some clients send a full path; keep only the last segment. */
    static String filename(String original) {
        if (original == null) {
            return "attachment";
        }
        String name = StringUtils.getFilename(StringUtils.cleanPath(original.replace('\\', '/')));
        return name == null || name.isBlank() || name.equals("..") ? "attachment" : name;
    }
}
