package com.emailmessenger.api;

import com.emailmessenger.domain.MailAccount;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.MailAccountService;
import com.emailmessenger.email.MailboxPollingService;
import com.emailmessenger.repository.UserRepository;
import com.emailmessenger.service.ConversationListItem;
import com.emailmessenger.service.ConversationShared;
import com.emailmessenger.service.OutgoingAttachment;
import com.emailmessenger.web.ChatSendService;
import com.emailmessenger.web.ChatService;
import com.emailmessenger.web.ConversationListService;
import com.emailmessenger.web.ConversationListService.ChatFilter;
import com.emailmessenger.web.UploadedAttachments;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.function.Supplier;

/**
 * docs/API.md §5.5–5.9. Delegates to the same {@link ConversationListService},
 * {@link ChatService}, {@link ChatSendService} and scope rule as the website's {@code /chats}; this
 * class only validates input and maps to the wire shape.
 */
@Service
class ApiConversationService {

    private static final Logger log = LoggerFactory.getLogger(ApiConversationService.class);

    static final int DEFAULT_PAGE_SIZE = 30;
    static final int MAX_PAGE_SIZE = 100;
    static final int DEFAULT_MESSAGE_LIMIT = 50;
    static final int MAX_MESSAGE_LIMIT = 200;

    private final UserRepository users;
    private final MailAccountService mailAccounts;
    private final MailboxPollingService polling;
    private final ConversationListService conversations;
    private final ChatService chats;
    private final ChatSendService sender;
    private final ApiSendIdempotency idempotency;

    ApiConversationService(UserRepository users, MailAccountService mailAccounts,
                           MailboxPollingService polling, ConversationListService conversations,
                           ChatService chats, ChatSendService sender, ApiSendIdempotency idempotency) {
        this.sender = sender;
        this.idempotency = idempotency;
        this.users = users;
        this.mailAccounts = mailAccounts;
        this.polling = polling;
        this.conversations = conversations;
        this.chats = chats;
    }

    @Transactional(readOnly = true)
    ApiDtos.ConversationPage list(ApiPrincipal principal, int page, int size, String query,
                                  Long mailboxId, String filterParam) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw invalid("page must be ≥ 0 and size between 1 and " + MAX_PAGE_SIZE + ".");
        }
        ChatFilter filter = filterParam == null || filterParam.isBlank()
                ? ChatFilter.ALL
                : ChatFilter.parse(filterParam).orElseThrow(() -> invalid("Unknown filter."));
        User owner = owner(principal);
        String scope = scope(owner, mailboxId);
        polling.refreshDueForUserAsync(owner.getId());
        Page<ConversationListItem> rows = conversations.list(owner, scope, query, filter, PageRequest.of(page, size));
        return ApiDtos.ConversationPage.of(rows, conversations.counts(owner, scope));
    }

    @Transactional(readOnly = true)
    ApiDtos.ConversationDetail get(ApiPrincipal principal, String key, Long mailboxId, Long threadId,
                                   Long before, int limit) {
        if (limit < 1 || limit > MAX_MESSAGE_LIMIT) {
            throw invalid("limit must be between 1 and " + MAX_MESSAGE_LIMIT + ".");
        }
        User owner = owner(principal);
        ChatService.ChatPage page;
        try {
            page = chats.page(owner, scope(owner, mailboxId), key, threadId, before, limit);
        } catch (ChatService.UnknownMessageException | ChatService.UnknownThreadException e) {
            throw new ApiException(HttpStatus.NOT_FOUND, "not_found", e.getMessage());
        }
        if (page == null) {
            throw noSuchConversation();
        }
        return ApiDtos.ConversationDetail.of(page);
    }

    /** docs/API.md §5.26. */
    @Transactional(readOnly = true)
    ApiDtos.SharedResponse shared(ApiPrincipal principal, String key, Long mailboxId) {
        User owner = owner(principal);
        ConversationShared shared = chats.shared(owner, scope(owner, mailboxId), key);
        if (shared == null) {
            throw noSuchConversation();
        }
        return ApiDtos.SharedResponse.of(key, shared);
    }

    @Transactional
    void markRead(ApiPrincipal principal, String key, Long mailboxId, Long threadId) {
        User owner = owner(principal);
        int inScope;
        try {
            inScope = chats.markRead(owner, scope(owner, mailboxId), key, threadId);
        } catch (ChatService.UnknownThreadException e) {
            throw new ApiException(HttpStatus.NOT_FOUND, "not_found", e.getMessage());
        }
        if (inScope == 0) {
            throw noSuchConversation();
        }
    }

    void file(ApiPrincipal principal, String key, ApiDtos.FilingRequest request) {
        if (request.archived() == null && request.muted() == null) {
            throw invalid("Give archived, muted or both.");
        }
        if (!chats.file(owner(principal), key, request.archived(), request.muted())) {
            throw noSuchConversation();
        }
    }

    /** Not transactional: {@link ChatSendService} keeps SMTP outside any database transaction. */
    ApiDtos.SendResponse send(ApiPrincipal principal, String key, Long mailboxId,
                              ApiDtos.SendMessageRequest request, List<MultipartFile> uploads,
                              String idempotencyKey) {
        ApiSendIdempotency.validate(idempotencyKey);
        User owner = owner(principal);
        MailAccount selected = mailbox(owner, mailboxId);
        List<OutgoingAttachment> files = UploadedAttachments.from(uploads);
        boolean asReply = request.asReply() != null && request.asReply();
        String fingerprint = ApiSendIdempotency.fingerprint(files, "messages", key, mailboxId,
                request.body(), request.subject(), asReply, request.replyToMessageId(), request.threadId());
        return sending(owner, idempotencyKey, fingerprint, () -> sender.sendToConversation(owner, selected, key,
                request.body(), request.subject(), asReply, request.replyToMessageId(), request.threadId(),
                files));
    }

    ApiDtos.SendResponse start(ApiPrincipal principal, Long mailboxId, ApiDtos.NewConversationRequest request,
                               List<MultipartFile> uploads, String idempotencyKey) {
        ApiSendIdempotency.validate(idempotencyKey);
        User owner = owner(principal);
        MailAccount selected = mailbox(owner, mailboxId);
        List<OutgoingAttachment> files = UploadedAttachments.from(uploads);
        String fingerprint = ApiSendIdempotency.fingerprint(files, "conversations", mailboxId,
                request.to() == null ? null : String.join("\n", request.to()), request.subject(), request.body());
        return sending(owner, idempotencyKey, fingerprint, () -> sender.startConversation(owner, selected,
                request.to(), request.subject(), request.body(), files));
    }

    /** docs/API.md §5.8.3. Not transactional, as {@link #send}. */
    ApiDtos.SendResponse resend(ApiPrincipal principal, String key, long messageId, Long mailboxId,
                                String idempotencyKey) {
        ApiSendIdempotency.validate(idempotencyKey);
        User owner = owner(principal);
        MailAccount selected = mailbox(owner, mailboxId);
        String fingerprint = ApiSendIdempotency.fingerprint("resend", key, mailboxId, messageId);
        return sending(owner, idempotencyKey, fingerprint,
                () -> sender.resend(owner, selected, key, messageId));
    }

    private ApiDtos.SendResponse sending(User owner, String idempotencyKey, String fingerprint,
                                         Supplier<ChatSendService.SendResult> send) {
        if (idempotencyKey == null) {
            return sending(send);
        }
        ApiSendIdempotency.Claim claim = idempotency.claim(owner.getId(), idempotencyKey, fingerprint);
        if (claim.replay() != null) {
            return claim.replay();
        }
        ApiDtos.SendResponse response;
        try {
            response = sending(send);
        } catch (ApiException nothingSent) {
            // Every ApiException from sending(send) is a rejection before SMTP or an SMTP refusal.
            idempotency.release(claim.requestId());
            throw nothingSent;
        }
        idempotency.complete(claim.requestId(), response);
        return response;
    }

    private static ApiDtos.SendResponse sending(Supplier<ChatSendService.SendResult> send) {
        try {
            return ApiDtos.SendResponse.of(send.get());
        } catch (ChatSendService.SendRejectedException e) {
            throw switch (e.reason()) {
                case NO_SUCH_CONVERSATION -> noSuchConversation();
                case NO_SUCH_MESSAGE, NO_SUCH_THREAD -> new ApiException(HttpStatus.NOT_FOUND, "not_found", e.getMessage());
                case NO_MEMBERS -> new ApiException(HttpStatus.CONFLICT, "no_recipients", e.getMessage());
                case NOT_RESENDABLE, ATTACHMENT_NOT_KEPT ->
                        new ApiException(HttpStatus.CONFLICT, "not_resendable", e.getMessage());
                case EMPTY_MESSAGE, NO_RECIPIENTS, BODY_TOO_LONG -> invalid(e.getMessage());
            };
        } catch (MailException e) {
            log.warn("API send failed: {}", e.getMessage());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "send_failed",
                    "Your mail server didn't accept the message. Nothing was sent.");
        }
    }

    private User owner(ApiPrincipal principal) {
        return users.findById(principal.userId())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "unauthorized", "Sign in again."));
    }

    /** The mailbox address to scope by (§5.5 scope rule), or {@code null} for all mailboxes. */
    private String scope(User owner, Long mailboxId) {
        return ConversationListService.scopeAddress(mailbox(owner, mailboxId), mailAccounts.list(owner));
    }

    /** The user's mailbox {@code mailboxId}, or {@code null} when none was asked for. */
    private MailAccount mailbox(User owner, Long mailboxId) {
        if (mailboxId == null) {
            return null;
        }
        return mailAccounts.list(owner).stream()
                .filter(a -> a.getId().equals(mailboxId))
                .findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "not_found", "No such mailbox."));
    }

    private static ApiException noSuchConversation() {
        return new ApiException(HttpStatus.NOT_FOUND, "not_found", "No such conversation.");
    }

    private static ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "validation_failed", message);
    }
}
