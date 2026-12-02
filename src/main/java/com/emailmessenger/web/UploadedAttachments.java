package com.emailmessenger.web;

import com.emailmessenger.service.OutgoingAttachment;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns uploaded files into {@link OutgoingAttachment}s for {@link ChatSendService}; shared by the
 * website's compose forms and the API's multipart sends (docs/API.md §5.8.2) so both name and drop
 * files by one rule. Empty (zero-byte) parts are dropped, as a browser sends one for an empty picker.
 */
public final class UploadedAttachments {

    static final String DEFAULT_NAME = "attachment";

    private UploadedAttachments() {
    }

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
                out.add(new OutgoingAttachment(filename(file.getOriginalFilename()), file.getContentType(),
                        file.getBytes()));
            } catch (IOException e) {
                throw new UncheckedIOException("Could not read uploaded attachment", e);
            }
        }
        return out;
    }

    /** Only the last path segment: some clients send a full local path as the filename. */
    static String filename(String original) {
        if (original == null) {
            return DEFAULT_NAME;
        }
        String cleaned = StringUtils.cleanPath(original);
        String name = cleaned.substring(cleaned.lastIndexOf('/') + 1).strip();
        return name.isEmpty() || name.equals("..") || name.equals(".") ? DEFAULT_NAME : name;
    }
}
