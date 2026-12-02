package com.emailmessenger.web;

import com.emailmessenger.service.OutgoingAttachment;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns uploaded files (website forms and docs/API.md §5.8.2) into {@link OutgoingAttachment}s, so
 * both paths name and type attachments by one rule.
 */
public final class UploadedFiles {

    static final String DEFAULT_NAME = "attachment";

    private UploadedFiles() {}

    /** Empty parts are skipped, as a form submits an untouched file input as an empty part. */
    public static List<OutgoingAttachment> toOutgoing(List<MultipartFile> files) {
        if (files == null) {
            return List.of();
        }
        List<OutgoingAttachment> out = new ArrayList<>();
        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) {
                continue;
            }
            String name = filename(file.getOriginalFilename());
            try {
                out.add(new OutgoingAttachment(name, contentType(file.getContentType(), name), file.getBytes()));
            } catch (IOException e) {
                throw new UncheckedIOException("Could not read uploaded attachment", e);
            }
        }
        return out;
    }

    /** The last path segment only: some clients send a full local path as the filename. */
    static String filename(String original) {
        String name = original == null ? null : StringUtils.getFilename(StringUtils.cleanPath(original));
        return name == null || name.isBlank() ? DEFAULT_NAME : name.trim();
    }

    /** Mobile pickers often cannot name a type; the extension is a better guess than octet-stream. */
    static String contentType(String declared, String filename) {
        if (declared != null && !declared.isBlank()
                && !MediaType.APPLICATION_OCTET_STREAM_VALUE.equalsIgnoreCase(declared.trim())) {
            return declared.trim();
        }
        return MediaTypeFactory.getMediaType(filename)
                .map(MediaType::toString)
                .orElse(MediaType.APPLICATION_OCTET_STREAM_VALUE);
    }
}
