package com.emailmessenger.web;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.NameSource;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.RecipientType;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.OwnerAddressService;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.repository.MessageRepository;
import com.emailmessenger.repository.ParticipantRepository;
import com.emailmessenger.service.ConversationKeyService;
import com.emailmessenger.service.ReplyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Renders the real chat template (/chats/{key}) and pins the layout the UI
 * relies on: the internal-notes popup, the side-by-side reply box + send
 * button, and attachment support.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ConversationRenderingIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired ConversationKeyService keyService;
    @Autowired OwnerAddressService ownerAddressService;
    @Autowired EmailThreadRepository threadRepository;
    @Autowired MessageRepository messageRepository;
    @Autowired ParticipantRepository participantRepository;

    @MockitoBean ReplyService replyService;

    private String conversationKey;

    @BeforeEach
    void setUp() {
        User owner = userService.register("conv-render@example.com", "password1", "Owner");
        Participant me = participantRepository.save(new Participant(owner, "conv-render@example.com", "Owner"));
        Participant ada = participantRepository.save(new Participant(owner, "ada-conv@acme.com", "Ada Lovelace"));
        EmailThread thread = threadRepository.save(new EmailThread(owner, "Project Athena", "<a-conv@x>"));
        Message m = new Message(thread, ada, "Project Athena", "First message", null,
                LocalDateTime.of(2026, 1, 1, 9, 0));
        m.addRecipient(me, RecipientType.TO);
        thread.addMessage(messageRepository.save(m), true);
        thread.setConversationKey(keyService.compute(thread, ownerAddressService.addressesFor(owner)));
        threadRepository.saveAndFlush(thread);
        conversationKey = thread.getConversationKey();
    }

    @Test
    @WithMockUser(username = "conv-render@example.com")
    void chatRendersSideBySideReplyWithAttachmentsAndNoInternalNotes() throws Exception {
        String body = mockMvc.perform(get("/chats/{key}", conversationKey))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        // Reply box and send button sit side by side in a stretch row.
        assertThat(body).contains("class=\"reply-row\"");
        assertThat(body).contains("reply-send");

        // Reply supports file attachments.
        assertThat(body).contains("enctype=\"multipart/form-data\"");
        assertThat(body).contains("name=\"attachments\"");
        assertThat(body).contains("Attach files");

        // Internal notes were removed entirely.
        assertThat(body).doesNotContain("team-notes");
        assertThat(body).doesNotContain("Internal notes");
    }

    @Test
    @WithMockUser(username = "conv-render@example.com")
    void picturesFromElsewhereWaitUntilTheUserAllowsThem() throws Exception {
        User owner = threadRepository.findOwners().getFirst();
        Participant ada = participantRepository.findByOwnerAndEmail(owner, "ada-conv@acme.com").orElseThrow();
        EmailThread news = threadRepository.save(new EmailThread(owner, "News", "<news-conv@x>"));
        Message m = new Message(news, ada, "News", null, "<p>Look</p><img src=\"https://t.example/a.png\">",
                LocalDateTime.of(2026, 1, 4, 9, 0));
        news.addMessage(messageRepository.save(m), true);
        news.setConversationKey(conversationKey);
        threadRepository.saveAndFlush(news);
        String loads = " src=\"https://t.example/a.png\"";
        assertThat(chatPage()).contains("data-remote-src=\"https://t.example/a.png\"", "Always from Ada Lovelace")
                .doesNotContain(loads);

        pictures("ada-conv@acme.com", true).andExpect(status().isNoContent());
        assertThat(chatPage()).contains(loads, "data-block-pictures=\"ada-conv@acme.com\"")
                .doesNotContain("data-show-pictures>");
        pictures("ada-conv@acme.com", false).andExpect(status().isNoContent());
        assertThat(chatPage()).doesNotContain(loads);
        pictures("nobody@acme.com", true).andExpect(status().isNotFound());

        mockMvc.perform(post("/account/pictures").with(csrf()).param("loadPictures", "true"));
        assertThat(chatPage()).contains(loads);
        mockMvc.perform(post("/account/pictures").with(csrf()));
        assertThat(chatPage()).doesNotContain(loads);
    }

    private ResultActions pictures(String email, boolean allowed) throws Exception {
        return mockMvc.perform(post("/contacts/pictures").with(csrf())
                .param("email", email).param("allowed", String.valueOf(allowed)));
    }

    @Test
    @WithMockUser(username = "conv-render@example.com")
    void archivingAndMutingFromTheHeader() throws Exception {
        assertThat(chatPage()).contains("aria-label=\"Archive\"", "aria-label=\"Mute\"");

        mockMvc.perform(post("/chats/{key}/filing", conversationKey).with(csrf())
                .param("archived", "true").param("muted", "true")).andExpect(status().isNoContent());

        assertThat(chatPage()).contains("aria-label=\"Move back to chats\"", "aria-label=\"Unmute\"");
        assertThat(mockMvc.perform(get("/chats")).andReturn().getResponse().getContentAsString())
                .contains("Everything is archived.", "title=\"Archived\"").doesNotContain("data-key=\"" + conversationKey);
        assertThat(mockMvc.perform(get("/chats?filter=archived")).andReturn().getResponse().getContentAsString())
                .contains("data-key=\"" + conversationKey, "aria-label=\"Muted\"");
        mockMvc.perform(post("/chats/nope/filing").with(csrf()).param("muted", "true"))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = "conv-render@example.com")
    void theRailSaysWhenANameWasReadFromTheSignature() throws Exception {
        User owner = threadRepository.findOwners().getFirst();
        Participant ada = participantRepository.findByOwnerAndEmail(owner, "ada-conv@acme.com").orElseThrow();
        assertThat(chatPage()).doesNotContain("Name from their signature");

        ada.nameFrom(NameSource.SIGNATURE, "Ada Lovelace");
        participantRepository.saveAndFlush(ada);
        assertThat(chatPage()).containsOnlyOnce("Name from their signature");

        // A group lists each member in a dropdown.
        Participant bob = participantRepository.save(new Participant(owner, "bob-conv@acme.com", "Bob"));
        EmailThread team = threadRepository.save(new EmailThread(owner, "Team", "<team-conv@x>"));
        Message m = new Message(team, ada, "Team", "Hi both.\n-- \nAda Lovelace", null,
                LocalDateTime.of(2026, 1, 3, 9, 0));
        m.addRecipient(bob, RecipientType.TO);
        team.addMessage(messageRepository.save(m), true);
        team.setConversationKey(keyService.compute(team, ownerAddressService.addressesFor(owner)));
        threadRepository.saveAndFlush(team);
        conversationKey = team.getConversationKey();
        assertThat(chatPage()).containsOnlyOnce("Name from their signature");
    }

    @Test
    @WithMockUser(username = "conv-render@example.com")
    void renamingFromTheRailChangesTheNameEverywhereOnThePage() throws Exception {
        assertThat(chatPage()).contains("data-rename-contact").doesNotContain("Name you gave them")
                .doesNotContain("data-rename-clear th:if").doesNotContain("Use “Ada Lovelace”");

        rename("ada-conv@acme.com", "Mum <3").andExpect(status().isNoContent());
        assertThat(chatPage())
                .contains("<title>Mum &lt;3 — ConexusMail</title>")
                .contains("Name you gave them · “Ada Lovelace” in their mail")
                .contains("Use “Ada Lovelace”")
                .doesNotContain("Mum <3");

        rename("nobody@acme.com", "Mum").andExpect(status().isNotFound());
        rename("ada-conv@acme.com", "x".repeat(101)).andExpect(status().isBadRequest());
        rename("ada-conv@acme.com", "").andExpect(status().isNoContent());
        assertThat(chatPage()).contains("<title>Ada Lovelace — ConexusMail</title>");
    }

    private ResultActions rename(String email, String name) throws Exception {
        return mockMvc.perform(post("/contacts/name").param("email", email).param("name", name).with(csrf()));
    }

    private String chatPage() throws Exception {
        return mockMvc.perform(get("/chats/{key}", conversationKey))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    @WithMockUser(username = "conv-render@example.com")
    void aConversationWithOnlyTheOwnersAddressesRenders() throws Exception {
        User owner = threadRepository.findOwners().getFirst();
        Participant me = participantRepository.findByOwnerAndEmail(owner, "conv-render@example.com").orElseThrow();
        EmailThread note = threadRepository.save(new EmailThread(owner, "Note to self", "<self@x>"));
        Message m = new Message(note, me, "Note to self", "Buy milk", null, LocalDateTime.of(2026, 1, 2, 9, 0));
        m.addRecipient(me, RecipientType.TO);
        note.addMessage(messageRepository.save(m), true);
        note.setConversationKey(keyService.compute(note, ownerAddressService.addressesFor(owner)));
        threadRepository.saveAndFlush(note);

        String body = mockMvc.perform(get("/chats/{key}", note.getConversationKey()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("Buy milk").contains("Only your own addresses.");
    }

    @Test
    @WithMockUser(username = "conv-render@example.com")
    void sentReplyWithAttachmentAndNoBodyAppearsAsOutboundBubble() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "attachments", "note.txt", "text/plain", "hi".getBytes());

        // Empty body + an attachment is allowed; ReplyService is mocked so no SMTP.
        mockMvc.perform(multipart("/chats/{key}/send", conversationKey).file(file)
                        .param("body", "").with(csrf()))
                .andExpect(status().is3xxRedirection());

        String body = mockMvc.perform(get("/chats/{key}", conversationKey))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        // The sent reply renders as a "you" bubble carrying the attachment chip.
        assertThat(body).contains("bubble-run-me");
        assertThat(body).contains("bubble-me");
        assertThat(body).contains("note.txt");
        assertThat(body).contains(">You<");

        // The sender's copy is kept, so the chip links to a download of the same bytes.
        var link = java.util.regex.Pattern.compile("href=\"/attachments/(\\d+)\"").matcher(body);
        assertThat(link.find()).isTrue();
        mockMvc.perform(get("/attachments/{id}", link.group(1)))
                .andExpect(status().isOk())
                .andExpect(content().bytes("hi".getBytes()));
    }
}
