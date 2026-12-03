package com.emailmessenger.api;

import com.emailmessenger.web.UploadedFiles;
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

    static final String REQUEST_PART = "request";
    static final String FILES_PART = "files";

    private final ApiConversationService conversations;
    private final ObjectMapper json;

    ApiConversationController(ApiConversationService conversations, ObjectMapper json) {
        this.conversations = conversations;
        this.json = json;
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
        return conversations.send(principal, key, mailboxId, request, List.of(), idempotencyKey);
    }

    /** docs/API.md §5.8.2: the JSON body as the {@code request} form field plus {@code files}. */
    @PostMapping(path = "/conversations/{key}/messages", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ApiDtos.SendResponse sendWithFiles(@AuthenticationPrincipal ApiPrincipal principal,
                                       @PathVariable String key,
                                       @RequestParam(required = false) Long mailboxId,
                                       @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
                                       @RequestParam(name = REQUEST_PART, required = false) String request,
                                       @RequestParam(name = FILES_PART, required = false) MultipartFile[] files) {
        return conversations.send(principal, key, mailboxId, parse(request, ApiDtos.SendMessageRequest.class),
                UploadedFiles.toOutgoing(files), idempotencyKey);
    }

    @PostMapping("/conversations")
    @ResponseStatus(HttpStatus.CREATED)
    ApiDtos.SendResponse start(@AuthenticationPrincipal ApiPrincipal principal,
                               @RequestParam(required = false) Long mailboxId,
                               @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
                               @RequestBody ApiDtos.NewConversationRequest request) {
        return conversations.start(principal, mailboxId, request, List.of(), idempotencyKey);
    }

    @PostMapping(path = "/conversations", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ApiDtos.SendResponse startWithFiles(@AuthenticationPrincipal ApiPrincipal principal,
                                        @RequestParam(required = false) Long mailboxId,
                                        @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
                                        @RequestParam(name = REQUEST_PART, required = false) String request,
                                        @RequestParam(name = FILES_PART, required = false) MultipartFile[] files) {
        return conversations.start(principal, mailboxId, parse(request, ApiDtos.NewConversationRequest.class),
                UploadedFiles.toOutgoing(files), idempotencyKey);
    }

    private <T> T parse(String request, Class<T> type) {
        if (request == null || request.isBlank()) {
            throw malformedRequestPart();
        }
        try {
            T parsed = json.readValue(request, type);
            if (parsed == null) {
                throw malformedRequestPart();
            }
            return parsed;
        } catch (JsonProcessingException e) {
            throw malformedRequestPart();
        }
    }

    private static ApiException malformedRequestPart() {
        return new ApiException(HttpStatus.BAD_REQUEST, "validation_failed",
                "The 'request' part is missing or not valid JSON.");
    }
}
