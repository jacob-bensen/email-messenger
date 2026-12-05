package com.emailmessenger.web;

import com.emailmessenger.service.OutgoingAttachment;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns uploaded files into {@link OutgoingAttachment}s with one rule for the website's compose
 * boxes and the API's multipart sends (docs/API.md §5.8.2).
 */
public final class UploadedAttachments {

    static final String DEFAULT_NAME = "attachment";

    private UploadedAttachments() {
    }

    /** Empty parts are skipped; the filename keeps only its last path segment. */
    public static List<OutgoingAttachment> from(List<MultipartFile> files) {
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

    static String filename(String original) {
        if (original == null) {
            return DEFAULT_NAME;
        }
        // Some clients send Windows paths; treat both separators as path breaks.
        String name = StringUtils.getFilename(StringUtils.cleanPath(original.replace('\\', '/')));
        return name == null || name.isBlank() ? DEFAULT_NAME : name.strip();
    }
}
