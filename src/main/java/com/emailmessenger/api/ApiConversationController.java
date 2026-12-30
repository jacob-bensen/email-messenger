package com.emailmessenger.api;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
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
                                   @RequestParam(required = false) Long threadId,
                                   @RequestParam(required = false) Long before,
                                   @RequestParam(defaultValue = "" + ApiConversationService.DEFAULT_MESSAGE_LIMIT)
                                   int limit) {
        return conversations.get(principal, key, mailboxId, threadId, before, limit);
    }

    /** docs/API.md §5.26. */
    @GetMapping("/conversations/{key}/shared")
    ApiDtos.SharedResponse shared(@AuthenticationPrincipal ApiPrincipal principal,
                                  @PathVariable String key,
                                  @RequestParam(required = false) Long mailboxId) {
        return conversations.shared(principal, key, mailboxId);
    }

    @PostMapping("/conversations/{key}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markRead(@AuthenticationPrincipal ApiPrincipal principal,
                  @PathVariable String key,
                  @RequestParam(required = false) Long mailboxId,
                  @RequestParam(required = false) Long threadId) {
        conversations.markRead(principal, key, mailboxId, threadId);
    }

    /** docs/API.md §5.28. */
    @PutMapping("/conversations/{key}/filing")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void file(@AuthenticationPrincipal ApiPrincipal principal, @PathVariable String key,
              @RequestBody ApiDtos.FilingRequest request) {
        conversations.file(principal, key, request);
    }

    @PostMapping("/conversations/{key}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    ApiDtos.SendResponse send(@AuthenticationPrincipal ApiPrincipal principal,
                              @PathVariable String key,
                              @RequestParam(required = false) Long mailboxId,
                              @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
                              @RequestBody ApiDtos.SendMessageRequest request) {
        return conversations.send(principal, key, mailboxId, request, List.of(), idempotencyKey);
    }

    /** docs/API.md §5.8.2. */
    @PostMapping(path = "/conversations/{key}/messages", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ApiDtos.SendResponse sendWithAttachments(@AuthenticationPrincipal ApiPrincipal principal,
                                             @PathVariable String key,
                                             @RequestParam(required = false) Long mailboxId,
                                             @RequestHeader(name = IDEMPOTENCY_KEY, required = false)
                                             String idempotencyKey,
                                             @RequestPart(REQUEST_PART) ApiDtos.SendMessageRequest request,
                                             @RequestPart(name = ATTACHMENTS_PART, required = false)
                                             List<MultipartFile> attachments) {
        return conversations.send(principal, key, mailboxId, request, attachments, idempotencyKey);
    }

    /** docs/API.md §5.8.3. */
    @PostMapping("/conversations/{key}/messages/{id}/resend")
    @ResponseStatus(HttpStatus.CREATED)
    ApiDtos.SendResponse resend(@AuthenticationPrincipal ApiPrincipal principal,
                                @PathVariable String key,
                                @PathVariable long id,
                                @RequestParam(required = false) Long mailboxId,
                                @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {
        return conversations.resend(principal, key, id, mailboxId, idempotencyKey);
    }

    @PostMapping("/conversations")
    @ResponseStatus(HttpStatus.CREATED)
    ApiDtos.SendResponse start(@AuthenticationPrincipal ApiPrincipal principal,
                               @RequestParam(required = false) Long mailboxId,
                               @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
                               @RequestBody ApiDtos.NewConversationRequest request) {
        return conversations.start(principal, mailboxId, request, List.of(), idempotencyKey);
    }

    /** docs/API.md §5.8.2. */
    @PostMapping(path = "/conversations", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ApiDtos.SendResponse startWithAttachments(@AuthenticationPrincipal ApiPrincipal principal,
                                              @RequestParam(required = false) Long mailboxId,
                                              @RequestHeader(name = IDEMPOTENCY_KEY, required = false)
                                              String idempotencyKey,
                                              @RequestPart(REQUEST_PART) ApiDtos.NewConversationRequest request,
                                              @RequestPart(name = ATTACHMENTS_PART, required = false)
                                              List<MultipartFile> attachments) {
        return conversations.start(principal, mailboxId, request, attachments, idempotencyKey);
    }
}
