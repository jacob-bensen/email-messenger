package com.emailmessenger.web;

import com.emailmessenger.service.OutgoingAttachment;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/** Uploaded files to {@link OutgoingAttachment}s, shared by the website's and the API's send paths. */
public final class UploadedAttachments {

    private UploadedAttachments() {
    }

    /** Skips null and empty parts; strips path segments from the client's filename. */
    public static List<OutgoingAttachment> from(List<MultipartFile> files) {
        if (files == null) {
            return List.of();
        }
        List<OutgoingAttachment> out = new ArrayList<>();
        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) {
                continue;
            }
            String name = StringUtils.getFilename(StringUtils.cleanPath(
                    file.getOriginalFilename() == null ? "" : file.getOriginalFilename()));
            if (name == null || name.isBlank()) {
                name = "attachment";
            }
            String type = file.getContentType() == null || file.getContentType().isBlank()
                    ? "application/octet-stream" : file.getContentType();
            try {
                out.add(new OutgoingAttachment(name, type, file.getBytes()));
            } catch (IOException e) {
                throw new UncheckedIOException("Could not read uploaded attachment", e);
            }
        }
        return out;
    }
}
