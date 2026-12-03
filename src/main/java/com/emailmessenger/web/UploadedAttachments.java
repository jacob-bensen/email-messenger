package com.emailmessenger.web;

import com.emailmessenger.service.OutgoingAttachment;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns uploaded files into {@link OutgoingAttachment}s, one rule for the
 * website's compose forms and the API's multipart sends (docs/API.md §5.8.2):
 * empty parts are skipped, path components are stripped from the filename.
 * Size caps are enforced earlier by {@code spring.servlet.multipart}.
 */
public final class UploadedAttachments {

    static final String DEFAULT_FILENAME = "attachment";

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

    static String filename(String original) {
        String name = StringUtils.getFilename(StringUtils.cleanPath(original == null ? "" : original));
        return name == null || name.isBlank() ? DEFAULT_FILENAME : name;
    }
}
