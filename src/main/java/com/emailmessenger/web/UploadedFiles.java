package com.emailmessenger.web;

import com.emailmessenger.service.OutgoingAttachment;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Uploaded files → {@link OutgoingAttachment}s, one rule for the website's
 * compose boxes and the API's multipart sends (docs/API.md §5.8.2).
 */
public final class UploadedFiles {

    static final String DEFAULT_NAME = "attachment";

    private UploadedFiles() {
    }

    /** Zero-byte parts are dropped (a browser posts one for an untouched file input). */
    public static List<OutgoingAttachment> toOutgoing(List<MultipartFile> files) {
        if (files == null) {
            return List.of();
        }
        List<OutgoingAttachment> out = new ArrayList<>();
        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) {
                continue;
            }
            String original = file.getOriginalFilename();
            String name = original == null || original.isBlank() ? DEFAULT_NAME : StringUtils.cleanPath(original);
            try {
                out.add(new OutgoingAttachment(name, file.getContentType(), file.getBytes()));
            } catch (IOException e) {
                throw new UncheckedIOException("Could not read uploaded attachment", e);
            }
        }
        return out;
    }
}
