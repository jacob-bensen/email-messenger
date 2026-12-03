package com.emailmessenger.api;

import com.emailmessenger.web.UploadedAttachments;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
class ApiConversationController {

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final ApiConversationService conversations;
    private final ObjectMapper objectMapper;

    ApiConversationController(ApiConversationService conversations, ObjectMapper objectMapper) {
        this.conversations = conversations;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/conversations")
    ApiDtos.ConversationPage list(@AuthenticationPrincipal ApiPrincipal principal,
                                  @RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "" + ApiConversationService.DEFAULT_PAGE_SIZE) int size,
                                  @RequestParam(name = "q", required = false) String query,
                                  @RequestParam(required = false) Long mailboxId,
                                  @RequestParam(required = false) String filter) {
        return conversations.list(principal, page, size, query, mailboxId, filter);
    }

    @GetMapping("/conversations/{key}")
    ApiDtos.ConversationDetail get(@AuthenticationPrincipal ApiPrincipal principal,
                                   @PathVariable String key,
                                   @RequestParam(required = false) Long mailboxId,
                                   @RequestParam(required = false) Long before,
                                   @RequestParam(defaultValue = "" + ApiConversationService.DEFAULT_MESSAGE_LIMIT)
                                   int limit) {
        return conversations.get(principal, key, mailboxId, before, limit);
    }

    @PostMapping("/conversations/{key}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markRead(@AuthenticationPrincipal ApiPrincipal principal,
                  @PathVariable String key,
                  @RequestParam(required = false) Long mailboxId) {
        conversations.markRead(principal, key, mailboxId);
    }

    @PostMapping(path = "/conversations/{key}/messages", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ApiDtos.SendResponse send(@AuthenticationPrincipal ApiPrincipal principal,
                              @PathVariable String key,
                              @RequestParam(required = false) Long mailboxId,
                              @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
                              @RequestBody ApiDtos.SendMessageRequest request) {
        return conversations.send(principal, key, mailboxId, request, List.of(), idempotencyKey);
    }

    /** docs/API.md §5.8.2: the same request as JSON in the {@code message} field, plus files. */
    @PostMapping(path = "/conversations/{key}/messages", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ApiDtos.SendResponse sendWithAttachments(@AuthenticationPrincipal ApiPrincipal principal,
                                             @PathVariable String key,
                                             @RequestParam(required = false) Long mailboxId,
                                             @RequestHeader(name = IDEMPOTENCY_KEY, required = false)
                                             String idempotencyKey,
                                             @RequestParam(name = "message", required = false) String message,
                                             @RequestParam(name = "attachments", required = false)
                                             List<MultipartFile> attachments) {
        return conversations.send(principal, key, mailboxId,
                messagePart(message, ApiDtos.SendMessageRequest.class),
                UploadedAttachments.from(attachments), idempotencyKey);
    }

    @PostMapping(path = "/conversations", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ApiDtos.SendResponse start(@AuthenticationPrincipal ApiPrincipal principal,
                               @RequestParam(required = false) Long mailboxId,
                               @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
                               @RequestBody ApiDtos.NewConversationRequest request) {
        return conversations.start(principal, mailboxId, request, List.of(), idempotencyKey);
    }

    @PostMapping(path = "/conversations", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ApiDtos.SendResponse startWithAttachments(@AuthenticationPrincipal ApiPrincipal principal,
                                              @RequestParam(required = false) Long mailboxId,
                                              @RequestHeader(name = IDEMPOTENCY_KEY, required = false)
                                              String idempotencyKey,
                                              @RequestParam(name = "message", required = false) String message,
                                              @RequestParam(name = "attachments", required = false)
                                              List<MultipartFile> attachments) {
        return conversations.start(principal, mailboxId,
                messagePart(message, ApiDtos.NewConversationRequest.class),
                UploadedAttachments.from(attachments), idempotencyKey);
    }

    /**
     * A plain text field rather than a JSON-typed part, so clients need not set a
     * per-part content type (docs/API.md §5.8.2).
     */
    private <T> T messagePart(String message, Class<T> type) {
        if (message == null || message.isBlank()) {
            throw invalidMessagePart();
        }
        try {
            T parsed = objectMapper.readValue(message, type);
            if (parsed == null) {
                throw invalidMessagePart();
            }
            return parsed;
        } catch (JsonProcessingException e) {
            throw invalidMessagePart();
        }
    }

    private static ApiException invalidMessagePart() {
        return new ApiException(HttpStatus.BAD_REQUEST, "validation_failed",
                "The 'message' field must hold the message as a JSON object.");
    }
}
