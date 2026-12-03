package com.emailmessenger.web;

import com.emailmessenger.service.OutgoingAttachment;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Uploaded files → {@link OutgoingAttachment}s, shared by the website's compose boxes and the
 * API's multipart sends (docs/API.md §5.8.2) so both name and skip files the same way.
 */
public final class UploadedFiles {

    static final String DEFAULT_NAME = "attachment";

    private UploadedFiles() {
    }

    /** Skips empty files; keeps only the last path segment of each client-supplied name. */
    public static List<OutgoingAttachment> toOutgoing(MultipartFile[] files) {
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
        // Some clients send Windows paths; cleanPath turns the backslashes into slashes first.
        String name = StringUtils.getFilename(StringUtils.cleanPath(original.strip()));
        return name == null || name.isBlank() ? DEFAULT_NAME : name;
    }
}
