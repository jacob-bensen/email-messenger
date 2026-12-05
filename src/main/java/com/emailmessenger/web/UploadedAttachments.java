package com.emailmessenger.web;

import com.emailmessenger.service.OutgoingAttachment;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns uploaded file parts into {@link OutgoingAttachment}s, the one rule for
 * the website's compose forms and the API's multipart sends (docs/API.md
 * §5.8.2): empty parts are skipped, names lose any client-side path, and a
 * missing type becomes {@code application/octet-stream}.
 */
public final class UploadedAttachments {

    static final String DEFAULT_NAME = "attachment";
    static final String DEFAULT_TYPE = "application/octet-stream";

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
            String type = StringUtils.hasText(file.getContentType()) ? file.getContentType() : DEFAULT_TYPE;
            try {
                out.add(new OutgoingAttachment(filename(file.getOriginalFilename()), type, file.getBytes()));
            } catch (IOException e) {
                throw new UncheckedIOException("Could not read uploaded attachment", e);
            }
        }
        return out;
    }

    /** Some clients (old IE, some Android pickers) send a full path; keep only its last segment. */
    static String filename(String original) {
        if (original == null) {
            return DEFAULT_NAME;
        }
        String name = StringUtils.getFilename(StringUtils.cleanPath(original.replace('\\', '/')));
        return StringUtils.hasText(name) ? name.strip() : DEFAULT_NAME;
    }
}
