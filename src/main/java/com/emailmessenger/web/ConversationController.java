package com.emailmessenger.web;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.MailAccount;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.MailAccountService;
import com.emailmessenger.email.MailboxPollingService;
import com.emailmessenger.service.ChatConversation;
import com.emailmessenger.service.ConversationShared;
import com.emailmessenger.billing.BillingBannerService;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The texting-style chats experience: a list of conversations (people and
 * groups, most-recent first) at {@code /chats}, and a single conversation's
 * unified timeline + compose box at {@code /chats/{key}}. Conversations are
 * keyed by the set of people involved — see
 * {@link com.emailmessenger.service.ConversationKeyService}.
 */
@Controller
class ConversationController {

    private static final Logger log = LoggerFactory.getLogger(ConversationController.class);

    private static final String SEND_FAILED =
            "Your message was not sent: the mail server didn’t accept it. The text is still here, so you can try again.";

    private static final int PAGE_SIZE = 30;

    private final ConversationListService conversationListService;
    private final ChatService chatService;
    private final ChatSendService chatSendService;
    private final UserService userService;
    private final BillingBannerService billingBannerService;
    private final MailboxPollingService mailboxPollingService;
    private final MailAccountService mailAccountService;

    ConversationController(ConversationListService conversationListService,
                           ChatService chatService,
                           UserService userService,
                           BillingBannerService billingBannerService,
                           MailboxPollingService mailboxPollingService,
                           MailAccountService mailAccountService,
                           ChatSendService chatSendService) {
        this.conversationListService = conversationListService;
        this.chatService = chatService;
        this.chatSendService = chatSendService;
        this.userService = userService;
        this.billingBannerService = billingBannerService;
        this.mailboxPollingService = mailboxPollingService;
        this.mailAccountService = mailAccountService;
    }

    @GetMapping("/chats")
    String list(@RequestParam(defaultValue = "0") int page,
                @RequestParam(name = "q", required = false) String query,
                @RequestParam(name = "mailbox", required = false) String mailboxParam,
                @RequestParam(name = "filter", required = false) String filterParam,
                Principal principal, Model model) {
        User owner = userService.requireByEmail(principal.getName());
        // Non-blocking refresh of due mailboxes, mirroring the old inbox.
        mailboxPollingService.refreshDueForUserAsync(owner.getId());
        List<MailAccount> accounts = mailAccountService.list(owner);
        // No mailbox param => the cross-account Dashboard (Hub); a param scopes to
        // that one account so its chats stay separate.
        MailAccount selected = selectMailbox(accounts, mailboxParam);
        populateList(owner, accounts, selected, query, ConversationListService.ChatFilter.parse(filterParam)
                .orElse(ConversationListService.ChatFilter.ALL), page, model);
        // No "chat" attribute => the workspace renders the list with an empty pane.
        return "chat";
    }

    /** The conversation list + dashboard model shared by the list and open-chat views. */
    private void populateList(User owner, List<MailAccount> accounts, MailAccount selected,
                              String query, ConversationListService.ChatFilter filter, int page, Model model) {
        String scope = ConversationListService.scopeAddress(selected, accounts);
        String trimmedQuery = query == null ? "" : query.trim();
        PageRequest pageable = PageRequest.of(Math.max(0, page), PAGE_SIZE);
        model.addAttribute("conversations",
                conversationListService.list(owner, scope, trimmedQuery, filter, pageable));
        model.addAttribute("chatCounts", conversationListService.counts(owner, scope));
        model.addAttribute("activeFilter", filter.name().toLowerCase(Locale.ROOT));
        model.addAttribute("isHub", selected == null);
        model.addAttribute("accountColors", accountColorMap(owner, accounts));
        model.addAttribute("fallbackAccount", fallbackAccount(owner, accounts));
        model.addAttribute("searchQuery", trimmedQuery);
        model.addAttribute("billingBanner", billingBannerService.bannerFor(owner).orElse(null));
        model.addAttribute("emailUnverified", !owner.isEmailVerified());
        applyMailboxModel(model, selected);
    }

    /**
     * Best-guess account for a conversation the headers can't attribute (e.g. it
     * arrived via a list/alias so the owner's address isn't a To/Cc participant):
     * the sole connected mailbox if there's exactly one, otherwise the account
     * email. Lets the Dashboard still tag every row instead of leaving a blank.
     */
    private static String fallbackAccount(User owner, List<MailAccount> accounts) {
        if (accounts.size() == 1) {
            String username = accounts.get(0).getUsername();
            if (username != null && !username.isBlank()) {
                return username.trim().toLowerCase(Locale.ROOT);
            }
        }
        return owner.getEmail() == null ? null : owner.getEmail().trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Stable color index per account address (owner's login plus each connected
     * mailbox), so the Dashboard can tint each conversation's account tag
     * consistently. Keyed by lowercased address.
     */
    private static Map<String, Integer> accountColorMap(User owner, List<MailAccount> accounts) {
        Map<String, Integer> colors = new LinkedHashMap<>();
        if (owner.getEmail() != null && !owner.getEmail().isBlank()) {
            colors.put(owner.getEmail().trim().toLowerCase(Locale.ROOT), colors.size());
        }
        for (MailAccount account : accounts) {
            String username = account.getUsername();
            if (username != null && !username.isBlank()) {
                colors.putIfAbsent(username.trim().toLowerCase(Locale.ROOT), colors.size());
            }
        }
        return colors;
    }

    @GetMapping("/chats/new")
    String compose(@RequestParam(name = "mailbox", required = false) String mailboxParam,
                   @RequestParam(name = "to", required = false) String to,
                   Principal principal, Model model) {
        User owner = userService.requireByEmail(principal.getName());
        MailAccount selected = selectMailbox(mailAccountService.list(owner), mailboxParam);
        applyMailboxModel(model, selected);
        model.addAttribute("toValue", to);
        return "compose";
    }

    /**
     * Starts a brand-new conversation: sends the email from the selected account
     * and records it pinned to the recipients' conversation key, so it lands in
     * (and opens) the chat with those people.
     */
    @PostMapping("/chats/new")
    String createMessage(@RequestParam(name = "to", required = false) String to,
                         @RequestParam(name = "subject", required = false) String subject,
                         @RequestParam(name = "body", required = false) String body,
                         @RequestParam(value = "attachments", required = false) List<MultipartFile> attachments,
                         @RequestParam(name = "mailbox", required = false) String mailboxParam,
                         Principal principal,
                         Model model,
                         RedirectAttributes redirectAttributes,
                         HttpServletResponse response) {
        User owner = userService.requireByEmail(principal.getName());
        MailAccount selected = selectMailbox(mailAccountService.list(owner), mailboxParam);
        ChatSendService.SendResult sent;
        try {
            sent = chatSendService.startConversation(owner, selected, to == null ? List.of() : List.of(to),
                    subject, body, UploadedAttachments.from(attachments));
        } catch (ChatSendService.SendRejectedException e) {
            return composeAgain(model, selected, e.getMessage(), to, subject, body);
        } catch (MailException e) {
            log.warn("Sending a new message failed: {}", e.getMessage());
            response.setStatus(HttpStatus.BAD_GATEWAY.value());
            return composeAgain(model, selected, SEND_FAILED, to, subject, body);
        }
        redirectAttributes.addFlashAttribute("successMessage", "Message sent.");
        return "redirect:/chats/" + sent.conversationKey() + mailboxQuery(selected);
    }

    private static String composeAgain(Model model, MailAccount selected, String error,
                                       String to, String subject, String body) {
        applyMailboxModel(model, selected);
        model.addAttribute("composeError", error);
        model.addAttribute("toValue", to);
        model.addAttribute("subjectValue", subject);
        model.addAttribute("bodyValue", body);
        return "compose";
    }

    /**
     * Foreground heartbeat: the open chats/chat page pings this ~every minute so
     * connected mailboxes refresh on a 1-minute cadence while in use. Returns the
     * number of newly imported messages so the page only reloads when something
     * actually arrived. Synchronous (mirrors the manual "Sync now" path) so the
     * count is accurate.
     */
    @PostMapping("/chats/refresh")
    @ResponseBody
    Map<String, Integer> refresh(Principal principal) {
        User owner = userService.requireByEmail(principal.getName());
        int imported = mailboxPollingService.refreshActiveUserNow(owner.getId());
        return Map.of("imported", imported);
    }

    @GetMapping("/chats/{key}")
    String chat(@PathVariable String key,
                @RequestParam(name = "mailbox", required = false) String mailboxParam,
                @RequestParam(name = "thread", required = false) String threadParam,
                Principal principal, Model model) {
        User owner = userService.requireByEmail(principal.getName());
        mailboxPollingService.refreshDueForUserAsync(owner.getId());
        List<MailAccount> accounts = mailAccountService.list(owner);
        MailAccount selected = selectMailbox(accounts, mailboxParam);
        String scope = ConversationListService.scopeAddress(selected, accounts);
        // Built before marking read so the thread chips still carry what arrived
        // while the conversation was closed (docs/API.md §5.6 unreadCount).
        ChatConversation conversation = chatFor(owner, scope, key);
        if (conversation == null) {
            return "redirect:/chats" + mailboxQuery(selected);
        }
        // Opening a conversation marks what it shows read: the picked thread, or
        // all of them (committed before the list/dashboard below re-read unread state).
        Long picked = threadPick(conversation, threadParam);
        chatService.markRead(owner, scope, key, picked);
        // The whole workspace: the list (so deep-links/reloads show it) plus the
        // open conversation in the pane.
        populateList(owner, accounts, selected, "", ConversationListService.ChatFilter.ALL, 0, model);
        model.addAttribute("chat", conversation);
        model.addAttribute("shared", ConversationShared.of(conversation));
        model.addAttribute("activeKey", key);
        model.addAttribute("threadPick", picked);
        model.addAttribute("replyForm", new ReplyForm());
        return "chat";
    }

    /**
     * Just the open conversation's pane (timeline + reply box + signatures),
     * returned as an HTML fragment so the list can swap conversations in place
     * without a full page reload. Marks it (or the picked thread) read like a full open.
     */
    @GetMapping("/chats/{key}/pane")
    String chatPane(@PathVariable String key,
                    @RequestParam(name = "mailbox", required = false) String mailboxParam,
                    @RequestParam(name = "thread", required = false) String threadParam,
                    Principal principal, Model model) {
        User owner = userService.requireByEmail(principal.getName());
        List<MailAccount> accounts = mailAccountService.list(owner);
        MailAccount selected = selectMailbox(accounts, mailboxParam);
        String scope = ConversationListService.scopeAddress(selected, accounts);
        ChatConversation conversation = chatFor(owner, scope, key);
        if (conversation == null) {
            return "fragments/chat-pane :: missing";
        }
        Long picked = threadPick(conversation, threadParam);
        chatService.markRead(owner, scope, key, picked);
        model.addAttribute("chat", conversation);
        model.addAttribute("shared", ConversationShared.of(conversation));
        model.addAttribute("activeKey", key);
        model.addAttribute("threadPick", picked);
        model.addAttribute("replyForm", new ReplyForm());
        model.addAttribute("billingBanner", billingBannerService.bannerFor(owner).orElse(null));
        applyMailboxModel(model, selected);
        return "fragments/chat-pane :: pane";
    }

    /**
     * Marks the open conversation read after a thread chip is picked on the
     * page: that thread, or all of them without {@code thread} (docs/API.md §3).
     */
    @PostMapping("/chats/{key}/read")
    ResponseEntity<Void> markRead(@PathVariable String key,
                                  @RequestParam(name = "mailbox", required = false) String mailboxParam,
                                  @RequestParam(name = "thread", required = false) Long thread,
                                  Principal principal) {
        User owner = userService.requireByEmail(principal.getName());
        List<MailAccount> accounts = mailAccountService.list(owner);
        String scope = ConversationListService.scopeAddress(selectMailbox(accounts, mailboxParam), accounts);
        try {
            return chatService.markRead(owner, scope, key, thread) == 0
                    ? ResponseEntity.notFound().build()
                    : ResponseEntity.noContent().build();
        } catch (ChatService.UnknownThreadException e) {
            return ResponseEntity.notFound().build();
        }
    }

    /** Archives, mutes or brings back a conversation; a missing field stays as it is (docs/API.md §3). */
    @PostMapping("/chats/{key}/filing")
    ResponseEntity<Void> file(@PathVariable String key,
                              @RequestParam(required = false) Boolean archived,
                              @RequestParam(required = false) Boolean muted,
                              Principal principal) {
        User owner = userService.requireByEmail(principal.getName());
        return chatService.file(owner, key, archived, muted)
                ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    /**
     * Sends a chat message. By default it goes out as a brand-new email with the
     * given (optional) subject; ticking "reply" instead continues the
     * conversation's most recent thread, a picked thread chip ({@code thread})
     * continues that thread, and a bubble's Reply button ({@code replyTo})
     * answers that message. Rules live in {@link ChatSendService}.
     */
    @PostMapping("/chats/{key}/send")
    String send(@PathVariable String key,
                @ModelAttribute("replyForm") ReplyForm replyForm,
                BindingResult bindingResult,
                @RequestParam(value = "subject", required = false) String subject,
                @RequestParam(value = "asReply", defaultValue = "false") boolean asReply,
                @RequestParam(value = "replyTo", required = false) Long replyTo,
                @RequestParam(value = "thread", required = false) Long thread,
                @RequestParam(value = "attachments", required = false) List<MultipartFile> attachments,
                @RequestParam(value = "mailbox", required = false) String mailboxParam,
                Principal principal,
                RedirectAttributes redirectAttributes,
                Model model,
                HttpServletResponse response) {
        User owner = userService.requireByEmail(principal.getName());
        List<MailAccount> accounts = mailAccountService.list(owner);
        MailAccount selected = selectMailbox(accounts, mailboxParam);
        try {
            chatSendService.sendToConversation(owner, selected, key, replyForm.getBody(), subject, asReply,
                    replyTo, thread, UploadedAttachments.from(attachments));
        } catch (ChatSendService.SendRejectedException e) {
            switch (e.reason()) {
                case EMPTY_MESSAGE, BODY_TOO_LONG -> {
                    bindingResult.rejectValue("body", "reply.invalid", e.getMessage());
                    if (!populateChat(owner, accounts, selected, key, model)) {
                        return "redirect:/chats" + mailboxQuery(selected);
                    }
                    model.addAttribute("threadPick", threadPick((ChatConversation) model.getAttribute("chat"),
                            thread == null ? null : thread.toString()));
                    return "chat";
                }
                case NO_MEMBERS, NO_SUCH_MESSAGE, NO_SUCH_THREAD -> {
                    redirectAttributes.addFlashAttribute("sendError", e.getMessage());
                    return "redirect:/chats/" + key + mailboxQuery(selected);
                }
                default -> {
                    return "redirect:/chats" + mailboxQuery(selected);
                }
            }
        } catch (MailException e) {
            log.warn("Send from the chat page failed: {}", e.getMessage());
            if (!populateChat(owner, accounts, selected, key, model)) {
                return "redirect:/chats" + mailboxQuery(selected);
            }
            model.addAttribute("threadPick", threadPick((ChatConversation) model.getAttribute("chat"),
                    thread == null ? null : thread.toString()));
            model.addAttribute("sendError", SEND_FAILED);
            response.setStatus(HttpStatus.BAD_GATEWAY.value());
            return "chat";
        }
        redirectAttributes.addFlashAttribute("successMessage",
                asReply || replyTo != null || thread != null ? "Reply sent." : "Message sent.");
        return "redirect:/chats/" + key + chatQuery(selected, thread);
    }

    /** "Send again" on a Not-delivered bubble (docs/API.md §5.8.3, same {@link ChatSendService#resend}). */
    @PostMapping("/chats/{key}/messages/{id}/resend")
    String resend(@PathVariable String key,
                  @PathVariable long id,
                  @RequestParam(value = "mailbox", required = false) String mailboxParam,
                  Principal principal,
                  RedirectAttributes redirectAttributes) {
        User owner = userService.requireByEmail(principal.getName());
        MailAccount selected = selectMailbox(mailAccountService.list(owner), mailboxParam);
        try {
            chatSendService.resend(owner, selected, key, id);
        } catch (ChatSendService.SendRejectedException e) {
            if (e.reason() == ChatSendService.Rejection.NO_SUCH_CONVERSATION) {
                return "redirect:/chats" + mailboxQuery(selected);
            }
            redirectAttributes.addFlashAttribute("sendError", e.getMessage());
            return "redirect:/chats/" + key + mailboxQuery(selected);
        }
        redirectAttributes.addFlashAttribute("successMessage", "Sent again.");
        return "redirect:/chats/" + key + mailboxQuery(selected);
    }

    private boolean populateChat(User owner, List<MailAccount> accounts, MailAccount selected,
                                 String key, Model model) {
        ChatConversation conversation = chatFor(owner, ConversationListService.scopeAddress(selected, accounts), key);
        if (conversation == null) {
            return false;
        }
        populateList(owner, accounts, selected, "", ConversationListService.ChatFilter.ALL, 0, model);
        model.addAttribute("chat", conversation);
        model.addAttribute("shared", ConversationShared.of(conversation));
        model.addAttribute("activeKey", key);
        return true;
    }

    private ChatConversation chatFor(User owner, String scope, String key) {
        return scope != null
                ? chatService.buildFor(owner, scope, key)
                : chatService.buildFor(owner, key);
    }

    /**
     * The account a view is scoped to: the one whose id matches
     * {@code mailboxParam}, or {@code null} when no (valid) mailbox is specified —
     * the cross-account Dashboard for the list, or the owner-wide timeline for a
     * single chat opened from it.
     */
    private static MailAccount selectMailbox(List<MailAccount> accounts, String mailboxParam) {
        Long id = parseId(mailboxParam);
        if (id == null) {
            return null;
        }
        for (MailAccount account : accounts) {
            if (account.getId().equals(id)) {
                return account;
            }
        }
        return null;
    }

    private static Long parseId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String mailboxQuery(MailAccount selected) {
        return selected != null ? "?mailbox=" + selected.getId() : "";
    }

    /** Keeps a picked thread chip across the post-send redirect, so the sent reply shows in it. */
    private static String chatQuery(MailAccount selected, Long thread) {
        if (thread == null) {
            return mailboxQuery(selected);
        }
        return (selected != null ? mailboxQuery(selected) + "&" : "?") + "thread=" + thread;
    }

    /**
     * The {@code ?thread=} pick of the website's thread chips, if it names one of
     * the conversation's threads in scope and there is more than one to pick
     * from; anything else (stale link, junk) just shows all threads.
     */
    static Long threadPick(ChatConversation conversation, String threadParam) {
        if (conversation == null || threadParam == null || conversation.threads().size() < 2) {
            return null;
        }
        try {
            long id = Long.parseLong(threadParam.trim());
            return conversation.threads().stream().anyMatch(t -> t.id() != null && t.id() == id) ? id : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Marks the active account so the sidebar highlights it and links carry it. */
    private static void applyMailboxModel(Model model, MailAccount selected) {
        if (selected != null) {
            model.addAttribute("navActiveMailboxId", selected.getId());
            model.addAttribute("selectedMailbox", selected.getUsername());
        }
    }
}
