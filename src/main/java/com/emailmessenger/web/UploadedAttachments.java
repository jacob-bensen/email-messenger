package com.emailmessenger.web;

import com.emailmessenger.service.OutgoingAttachment;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns uploaded files into {@link OutgoingAttachment}s for the website's
 * compose boxes and the API's multipart sends (docs/API.md §5.8.2). The size
 * caps are re-checked here because the container only enforces them when it
 * parses the request itself (not for MockMvc or a pre-parsed request).
 */
@Component
public class UploadedAttachments {

    public static final String TOO_LARGE_CODE = "attachment_too_large";
    public static final String TOO_LARGE_MESSAGE =
            "Those attachments are too large to send. Keep each file under 10 MB and the total under 25 MB.";
    static final String DEFAULT_FILENAME = "attachment";

    private final long maxFileBytes;
    private final long maxRequestBytes;

    UploadedAttachments(@Value("${spring.servlet.multipart.max-file-size:10MB}") DataSize maxFileSize,
                        @Value("${spring.servlet.multipart.max-request-size:25MB}") DataSize maxRequestSize) {
        this.maxFileBytes = maxFileSize.toBytes();
        this.maxRequestBytes = maxRequestSize.toBytes();
    }

    /**
     * Empty parts are skipped (a browser sends one for an untouched file
     * input). Over a cap → {@link MaxUploadSizeExceededException}.
     */
    public List<OutgoingAttachment> of(MultipartFile[] files) {
        if (files == null) {
            return List.of();
        }
        List<OutgoingAttachment> out = new ArrayList<>();
        long total = 0;
        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) {
                continue;
            }
            if (file.getSize() > maxFileBytes) {
                throw new MaxUploadSizeExceededException(maxFileBytes);
            }
            total += file.getSize();
            if (total > maxRequestBytes) {
                throw new MaxUploadSizeExceededException(maxRequestBytes);
            }
            String original = StringUtils.getFilename(StringUtils.cleanPath(
                    file.getOriginalFilename() == null ? "" : file.getOriginalFilename()));
            String name = original == null || original.isBlank() ? DEFAULT_FILENAME : original;
            try {
                out.add(new OutgoingAttachment(name, file.getContentType(), file.getBytes()));
            } catch (IOException e) {
                throw new UncheckedIOException("Could not read uploaded attachment", e);
            }
        }
        return out;
    }
}
