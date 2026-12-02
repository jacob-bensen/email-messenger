package com.emailmessenger.web;

import com.emailmessenger.service.OutgoingAttachment;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/** Uploaded files as {@link OutgoingAttachment}s, one rule for the website and the API (docs/API.md §5.8.2). */
public final class UploadedAttachments {

    private UploadedAttachments() {}

    public static List<OutgoingAttachment> of(List<MultipartFile> files) {
        if (files == null) {
            return List.of();
        }
        List<OutgoingAttachment> out = new ArrayList<>();
        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) {
                continue;
            }
            try {
                out.add(new OutgoingAttachment(filename(file.getOriginalFilename()), file.getContentType(),
                        file.getBytes()));
            } catch (IOException e) {
                throw new UncheckedIOException("Could not read uploaded attachment", e);
            }
        }
        return out;
    }

    /** Browsers and HTTP clients may send a full client path; only its last segment names the file. */
    static String filename(String original) {
        if (original == null || original.isBlank()) {
            return "attachment";
        }
        String cleaned = StringUtils.cleanPath(original);
        String name = cleaned.substring(cleaned.lastIndexOf('/') + 1).trim();
        return name.isEmpty() ? "attachment" : name;
    }
}
