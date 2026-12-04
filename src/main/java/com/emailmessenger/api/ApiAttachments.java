package com.emailmessenger.api;

import com.emailmessenger.service.OutgoingAttachment;
import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/** The multipart send form's file parts (docs/API.md §5.8.2). */
final class ApiAttachments {

    static final int MAX_FILES = 10;
    /** Matches {@code spring.servlet.multipart.max-file-size}; checked again so the rule holds without it. */
    static final long MAX_FILE_BYTES = 10L * 1024 * 1024;
    static final String DEFAULT_NAME = "attachment";
    static final String DEFAULT_TYPE = "application/octet-stream";

    private ApiAttachments() {
    }

    static List<OutgoingAttachment> from(List<MultipartFile> parts) {
        if (parts == null) {
            return List.of();
        }
        List<OutgoingAttachment> out = new ArrayList<>();
        for (MultipartFile part : parts) {
            if (part == null || part.isEmpty()) {
                continue;
            }
            try {
                out.add(new OutgoingAttachment(filename(part.getOriginalFilename()),
                        StringUtils.hasText(part.getContentType()) ? part.getContentType() : DEFAULT_TYPE,
                        part.getBytes()));
            } catch (IOException e) {
                throw new UncheckedIOException("Could not read uploaded attachment", e);
            }
        }
        return out;
    }

    /** Strips any client-side directory (both separators) so only the base name reaches the email. */
    static String filename(String original) {
        if (original == null) {
            return DEFAULT_NAME;
        }
        String name = original.substring(Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\')) + 1).strip();
        return name.isEmpty() || name.equals(".") || name.equals("..") ? DEFAULT_NAME : name;
    }

    static void check(List<OutgoingAttachment> files) {
        if (files.size() > MAX_FILES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "validation_failed",
                    "Attach at most " + MAX_FILES + " files.");
        }
        for (OutgoingAttachment file : files) {
            if (file.content().length > MAX_FILE_BYTES) {
                throw tooLarge();
            }
        }
    }

    static ApiException tooLarge() {
        return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "attachments_too_large",
                "Those attachments are too large to send. Keep each file under 10 MB and the total under 25 MB.");
    }

    /** Name, type and content digest of each file, in order; empty for a send without files. */
    static String fingerprint(List<OutgoingAttachment> files) {
        if (files.isEmpty()) {
            return "";
        }
        try {
            StringBuilder out = new StringBuilder();
            for (OutgoingAttachment file : files) {
                byte[] digest = MessageDigest.getInstance("SHA-256").digest(file.content());
                out.append(file.filename().length()).append(':').append(file.filename())
                        .append('|').append(file.contentType().length()).append(':').append(file.contentType())
                        .append('|').append(HexFormat.of().formatHex(digest)).append(';');
            }
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
