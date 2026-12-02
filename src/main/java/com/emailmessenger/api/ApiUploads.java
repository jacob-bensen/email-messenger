package com.emailmessenger.api;

import com.emailmessenger.service.OutgoingAttachment;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * docs/API.md §5.8.2: turns the {@code attachments} parts of a multipart send into
 * {@link OutgoingAttachment}s. The servlet container enforces the byte limits on a real
 * server; they are checked again here so they hold whatever the multipart configuration says.
 */
final class ApiUploads {

    static final int MAX_FILES = 10;
    static final long MAX_FILE_BYTES = 10L * 1024 * 1024;
    static final long MAX_TOTAL_BYTES = 25L * 1024 * 1024;
    static final String DEFAULT_FILENAME = "attachment";

    private ApiUploads() {
    }

    static List<OutgoingAttachment> toAttachments(List<MultipartFile> parts) {
        if (parts == null || parts.isEmpty()) {
            return List.of();
        }
        List<MultipartFile> files = parts.stream().filter(f -> f != null && !f.isEmpty()).toList();
        if (files.size() > MAX_FILES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "validation_failed",
                    "Attach at most " + MAX_FILES + " files.");
        }
        long total = 0;
        for (MultipartFile file : files) {
            total += file.getSize();
            if (file.getSize() > MAX_FILE_BYTES || total > MAX_TOTAL_BYTES) {
                throw tooLarge();
            }
        }
        List<OutgoingAttachment> out = new ArrayList<>(files.size());
        for (MultipartFile file : files) {
            try {
                out.add(new OutgoingAttachment(filename(file.getOriginalFilename()),
                        contentType(file.getContentType()), file.getBytes()));
            } catch (IOException e) {
                throw new UncheckedIOException("Could not read uploaded attachment", e);
            }
        }
        return out;
    }

    static ApiException tooLarge() {
        return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "payload_too_large",
                "Those attachments are too large. Keep each file under 10 MB and the total under 25 MB.");
    }

    /** Clients may send a full path (some pickers do); only the last segment is a filename. */
    static String filename(String original) {
        if (original == null) {
            return DEFAULT_FILENAME;
        }
        String name = original.substring(Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\')) + 1).strip();
        return name.isEmpty() ? DEFAULT_FILENAME : name;
    }

    private static String contentType(String declared) {
        return declared == null || declared.isBlank() ? "application/octet-stream" : declared;
    }

    /** The §5.8.1 fingerprint part for the files: name, type and content hash of each, in order. */
    static String fingerprint(List<OutgoingAttachment> attachments) {
        if (attachments.isEmpty()) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        for (OutgoingAttachment a : attachments) {
            out.append(a.filename().length()).append(':').append(a.filename())
                    .append('|').append(a.contentType()).append('|').append(sha256(a.content())).append('\n');
        }
        return out.toString();
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
