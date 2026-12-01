package com.emailmessenger.web;

import com.emailmessenger.service.OutgoingAttachment;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns uploaded files into {@link OutgoingAttachment}s for {@link ChatSendService}, for both the
 * website's compose boxes and the API's multipart sends (docs/API.md §5.8.2), so the two accept
 * files by the same rules.
 */
public final class UploadedAttachments {

    static final String DEFAULT_NAME = "attachment";

    private UploadedAttachments() {
    }

    /** Empty uploads (a picker left blank, a 0-byte part) are skipped. */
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

    /** Some browsers and clients send a full local path; recipients should only see the name. */
    static String filename(String original) {
        if (original == null) {
            return DEFAULT_NAME;
        }
        String name = original.substring(Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\')) + 1).strip();
        return name.isEmpty() || name.equals(".") || name.equals("..") ? DEFAULT_NAME : name;
    }
}
