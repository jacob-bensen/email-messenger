package com.emailmessenger.api;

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
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
class ApiConversationController {

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    static final String REQUEST_PART = "request";
    static final String ATTACHMENTS_PART = "attachments";

    private final ApiConversationService conversations;

    ApiConversationController(ApiConversationService conversations) {
        this.conversations = conversations;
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

    @PostMapping("/conversations/{key}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    ApiDtos.SendResponse send(@AuthenticationPrincipal ApiPrincipal principal,
                              @PathVariable String key,
                              @RequestParam(required = false) Long mailboxId,
                              @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
                              @RequestBody ApiDtos.SendMessageRequest request) {
        return conversations.send(principal, key, mailboxId, request, null, idempotencyKey);
    }

    /** docs/API.md §5.8.2: the same send with files. */
    @PostMapping(path = "/conversations/{key}/messages", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ApiDtos.SendResponse sendWithFiles(@AuthenticationPrincipal ApiPrincipal principal,
                                       @PathVariable String key,
                                       @RequestParam(required = false) Long mailboxId,
                                       @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
                                       @RequestPart(REQUEST_PART) ApiDtos.SendMessageRequest request,
                                       @RequestPart(name = ATTACHMENTS_PART, required = false)
                                       List<MultipartFile> attachments) {
        return conversations.send(principal, key, mailboxId, request, orEmpty(attachments), idempotencyKey);
    }

    @PostMapping("/conversations")
    @ResponseStatus(HttpStatus.CREATED)
    ApiDtos.SendResponse start(@AuthenticationPrincipal ApiPrincipal principal,
                               @RequestParam(required = false) Long mailboxId,
                               @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
                               @RequestBody ApiDtos.NewConversationRequest request) {
        return conversations.start(principal, mailboxId, request, null, idempotencyKey);
    }

    @PostMapping(path = "/conversations", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ApiDtos.SendResponse startWithFiles(@AuthenticationPrincipal ApiPrincipal principal,
                                        @RequestParam(required = false) Long mailboxId,
                                        @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
                                        @RequestPart(REQUEST_PART) ApiDtos.NewConversationRequest request,
                                        @RequestPart(name = ATTACHMENTS_PART, required = false)
                                        List<MultipartFile> attachments) {
        return conversations.start(principal, mailboxId, request, orEmpty(attachments), idempotencyKey);
    }

    /** Non-null marks the multipart form for the service, even when no file was attached. */
    private static List<MultipartFile> orEmpty(List<MultipartFile> attachments) {
        return attachments == null ? List.of() : attachments;
    }
}
