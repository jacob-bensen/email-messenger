package com.emailmessenger.web;

import com.emailmessenger.service.OutgoingAttachment;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/** Uploaded files → {@link OutgoingAttachment}s, one rule for the website forms and the API (§5.8.2). */
public final class UploadedAttachments {

    private UploadedAttachments() {
    }

    public static List<OutgoingAttachment> of(List<MultipartFile> files) {
        if (files == null) {
            return List.of();
        }
        List<OutgoingAttachment> out = new ArrayList<>();
        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) {
                continue;
            }
            String name = StringUtils.cleanPath(
                    file.getOriginalFilename() == null || file.getOriginalFilename().isBlank()
                            ? "attachment" : file.getOriginalFilename());
            try {
                out.add(new OutgoingAttachment(name, file.getContentType(), file.getBytes()));
            } catch (IOException e) {
                throw new UncheckedIOException("Could not read uploaded attachment", e);
            }
        }
        return out;
    }
}
