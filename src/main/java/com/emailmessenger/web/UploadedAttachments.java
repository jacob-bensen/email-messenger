package com.emailmessenger.web;

import com.emailmessenger.service.OutgoingAttachment;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Converts uploaded files for {@link ChatSendService}, shared by the website's compose boxes and the
 * API's multipart sends (docs/API.md §5.8.2) so both name and filter files the same way.
 */
public final class UploadedAttachments {

    private UploadedAttachments() {
    }

    /** Browsers post an empty part when no file was chosen, so zero-byte parts are skipped. */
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

    /** Drops any client-side directory (both separators) so only the base name reaches the email. */
    static String filename(String original) {
        if (original == null) {
            return "attachment";
        }
        String name = StringUtils.getFilename(StringUtils.cleanPath(original.replace('\\', '/')));
        return name == null || name.isBlank() ? "attachment" : name.strip();
    }
}
