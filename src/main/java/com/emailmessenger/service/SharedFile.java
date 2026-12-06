package com.emailmessenger.service;

import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.Message;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One attachment of a conversation, for its "Shared files" list (docs/API.md §5.26
 * and the website's chat side panel). Built inside the read transaction.
 */
public record SharedFile(Long id, String filename, String mimeType, Long sizeBytes, boolean downloadable,
                         Long messageId, LocalDateTime sentAt, boolean outbound, SenderView sender) {

    public Long sentAtEpochMilli() {
        return sentAt == null ? null : sentAt.toInstant(ZoneOffset.UTC).toEpochMilli();
    }

    /** "820 B", "12 KB", "3.4 MB", "48 MB" (as the mobile app writes sizes); empty when unknown. */
    public String sizeLabel() {
        if (sizeBytes == null || sizeBytes < 0) {
            return "";
        }
        if (sizeBytes < 1024) {
            return sizeBytes + " B";
        }
        if (sizeBytes < 1024 * 1024) {
            return Math.round(sizeBytes / 1024.0) + " KB";
        }
        double mb = sizeBytes / (1024.0 * 1024.0);
        return mb < 10 ? String.format(Locale.ROOT, "%.1f MB", mb) : Math.round(mb) + " MB";
    }

    /**
     * Every attachment of {@code timeline} (oldest message first), newest message
     * first; a message's own files keep the email's order.
     */
    public static List<SharedFile> newestFirst(List<Message> timeline) {
        List<SharedFile> files = new ArrayList<>();
        for (int i = timeline.size() - 1; i >= 0; i--) {
            Message message = timeline.get(i);
            if (message.getAttachments().isEmpty()) {
                continue;
            }
            SenderView sender = SenderView.from(message.getSender());
            for (Attachment a : message.getAttachments()) {
                files.add(new SharedFile(a.getId(), a.getFilename(), a.getMimeType(), a.getSizeBytes(),
                        a.isContentStored(), message.getId(), message.getSentAt(), message.isOutbound(), sender));
            }
        }
        return List.copyOf(files);
    }
}
