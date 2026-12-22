package com.emailmessenger.web;

import com.emailmessenger.domain.ContactsChangedEvent;
import com.emailmessenger.domain.DevicesChangedEvent;
import com.emailmessenger.domain.UserSettingsChangedEvent;
import com.emailmessenger.email.ConversationsRekeyedEvent;
import com.emailmessenger.email.DeliveryFailedEvent;
import com.emailmessenger.email.NewMailEvent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class ChatEventStreamTest {

    private final List<SseEmitter> created = new ArrayList<>();

    // Spy the emitters so the sends (which SseEmitter buffers until a real
    // async request attaches) can be observed.
    private final ChatEventStream stream = new ChatEventStream() {
        @Override
        protected SseEmitter createEmitter() {
            SseEmitter spy = Mockito.spy(new SseEmitter(1000L));
            created.add(spy);
            return spy;
        }
    };

    @Test
    void newMailEventIsSentToEverySubscriberOfThatUser() throws IOException {
        stream.subscribe(1L);
        stream.subscribe(1L); // second tab

        stream.onNewMail(new NewMailEvent(1L, 3, List.of(), List.of()));

        verify(created.get(0)).send(any(SseEmitter.SseEventBuilder.class));
        verify(created.get(1)).send(any(SseEmitter.SseEventBuilder.class));
    }

    @Test
    void otherUsersAreNotNotified() throws IOException {
        stream.subscribe(1L);
        stream.subscribe(2L);

        stream.onNewMail(new NewMailEvent(1L, 1, List.of(), List.of()));

        verify(created.get(0)).send(any(SseEmitter.SseEventBuilder.class));
        verify(created.get(1), never()).send(any(SseEmitter.SseEventBuilder.class));
    }

    @Test
    void deadEmitterIsDroppedOnSendFailure() throws IOException {
        stream.subscribe(1L);
        doThrow(new IOException("broken pipe"))
                .when(created.get(0)).send(any(SseEmitter.SseEventBuilder.class));

        stream.onNewMail(new NewMailEvent(1L, 1, List.of(), List.of()));

        assertThat(stream.activeCount(1L)).isZero();
    }

    @Test
    void keepaliveReapsDeadEmittersAndPingsLiveOnes() throws IOException {
        stream.subscribe(1L);
        stream.subscribe(1L);
        doThrow(new IOException("gone"))
                .when(created.get(0)).send(any(SseEmitter.SseEventBuilder.class));

        stream.keepalive();

        assertThat(stream.activeCount(1L)).isEqualTo(1);
        verify(created.get(1)).send(any(SseEmitter.SseEventBuilder.class));

        // The survivor still gets real events afterwards.
        stream.onNewMail(new NewMailEvent(1L, 2, List.of(), List.of()));
        verify(created.get(1), times(2)).send(any(SseEmitter.SseEventBuilder.class));
    }

    @Test
    void eventForUserWithNoSubscribersIsANoOp() {
        stream.onNewMail(new NewMailEvent(99L, 1, List.of(), List.of()));
        assertThat(stream.activeCount(99L)).isZero();
    }

    @Test
    void sendsAndReadsGoOutUnderTheirOwnEventNames() throws IOException {
        stream.subscribe(1L);

        stream.onConversationChanged(new ConversationChangedEvent(
                1L, ConversationChangedEvent.Kind.SENT, List.of("aaaa"), List.of(7L)));
        stream.onConversationChanged(new ConversationChangedEvent(
                1L, ConversationChangedEvent.Kind.READ, List.of("aaaa"), List.of(7L, 9L)));

        ArgumentCaptor<SseEmitter.SseEventBuilder> sent = ArgumentCaptor.forClass(SseEmitter.SseEventBuilder.class);
        verify(created.get(0), times(2)).send(sent.capture());
        assertThat(rendered(sent.getAllValues().get(0)))
                .startsWith("event:message-sent\n")
                .contains("data:{\"conversationKeys\":[\"aaaa\"],\"threadIds\":[7]}");
        assertThat(rendered(sent.getAllValues().get(1)))
                .startsWith("event:conversation-read\n").contains("data:{\"conversationKeys\":[\"aaaa\"],\"threadIds\":[7,9]}");
    }

    @Test
    void deliveryFailuresGoOutAsMessageStatusToThatUserOnly() throws IOException {
        stream.subscribe(1L);
        stream.subscribe(2L);

        stream.onDeliveryFailed(new DeliveryFailedEvent(1L, List.of("cccc")));

        ArgumentCaptor<SseEmitter.SseEventBuilder> sent = ArgumentCaptor.forClass(SseEmitter.SseEventBuilder.class);
        verify(created.get(0)).send(sent.capture());
        assertThat(rendered(sent.getValue()))
                .startsWith("event:message-status\n").contains("data:{\"conversationKeys\":[\"cccc\"]}");
        verify(created.get(1), never()).send(any(SseEmitter.SseEventBuilder.class));
    }

    @Test
    void rekeyedConversationsGoOutWithWhereTheyWent() throws IOException {
        stream.subscribe(1L);
        stream.subscribe(2L);

        stream.onConversationsRekeyed(new ConversationsRekeyedEvent(1L,
                List.of(new ConversationsRekeyedEvent.Move("aaaa", "bbbb")), List.of("bbbb")));

        ArgumentCaptor<SseEmitter.SseEventBuilder> sent = ArgumentCaptor.forClass(SseEmitter.SseEventBuilder.class);
        verify(created.get(0)).send(sent.capture());
        assertThat(rendered(sent.getValue())).startsWith("event:conversations-rekeyed\n")
                .contains("data:{\"moved\":[{\"from\":\"aaaa\",\"to\":\"bbbb\"}],\"conversationKeys\":[\"bbbb\"]}");
        verify(created.get(1), never()).send(any(SseEmitter.SseEventBuilder.class));
    }

    @Test
    void conversationChangesReachOnlyThatUser() throws IOException {
        stream.subscribe(1L);
        stream.subscribe(2L);

        stream.onConversationChanged(new ConversationChangedEvent(
                2L, ConversationChangedEvent.Kind.READ, List.of("bbbb"), List.of()));

        verify(created.get(0), never()).send(any(SseEmitter.SseEventBuilder.class));
        verify(created.get(1)).send(any(SseEmitter.SseEventBuilder.class));
    }

    @Test
    void revokingATokenCompletesItsStreamsAndTellsTheOthers() throws IOException {
        stream.subscribe(1L, 10L); // the revoked phone
        stream.subscribe(1L, 11L); // another phone
        stream.subscribe(1L);      // a website tab
        stream.subscribe(2L, 20L); // someone else

        stream.onDevicesChanged(new DevicesChangedEvent(1L, List.of(10L)));

        verify(created.get(0)).complete();
        verify(created.get(0), never()).send(any(SseEmitter.SseEventBuilder.class));
        assertThat(stream.activeCount(1L)).isEqualTo(2);
        for (SseEmitter told : List.of(created.get(1), created.get(2))) {
            ArgumentCaptor<SseEmitter.SseEventBuilder> sent = ArgumentCaptor.forClass(SseEmitter.SseEventBuilder.class);
            verify(told).send(sent.capture());
            assertThat(rendered(sent.getValue())).startsWith("event:devices-changed\n").contains("data:{}");
            verify(told, never()).complete();
        }
        verify(created.get(3), never()).send(any(SseEmitter.SseEventBuilder.class));
        verify(created.get(3), never()).complete();
    }

    @Test
    void aSignInClosesNothing() throws IOException {
        stream.subscribe(1L, 10L);

        stream.onDevicesChanged(DevicesChangedEvent.signedIn(1L));

        verify(created.get(0)).send(any(SseEmitter.SseEventBuilder.class));
        verify(created.get(0), never()).complete();
    }

    @Test
    void settingsChangesGoOutUnderTheirOwnNamesWithAnEmptyObject() throws IOException {
        stream.subscribe(1L);
        stream.subscribe(2L);

        stream.onSettingsChanged(new UserSettingsChangedEvent(1L, UserSettingsChangedEvent.Kind.MAILBOXES));
        stream.onSettingsChanged(new UserSettingsChangedEvent(1L, UserSettingsChangedEvent.Kind.ACCOUNT));

        ArgumentCaptor<SseEmitter.SseEventBuilder> sent = ArgumentCaptor.forClass(SseEmitter.SseEventBuilder.class);
        verify(created.get(0), times(2)).send(sent.capture());
        assertThat(rendered(sent.getAllValues().get(0))).startsWith("event:mailboxes-changed\n").contains("data:{}");
        assertThat(rendered(sent.getAllValues().get(1))).startsWith("event:account-changed\n").contains("data:{}");
        verify(created.get(1), never()).send(any(SseEmitter.SseEventBuilder.class));
    }

    private static String rendered(SseEmitter.SseEventBuilder event) {
        StringBuilder out = new StringBuilder();
        event.build().forEach(part -> out.append(part.getData()));
        return out.toString();
    }

    @Test
    void newMailPayloadCarriesCountConversationKeysAndThreadIds() {
        assertThat(ChatEventStream.newMailData(
                new NewMailEvent(1L, 2, List.of("aaaa", "bbbb"), List.of(7L, 41L))))
                .isEqualTo("{\"imported\":2,\"conversationKeys\":[\"aaaa\",\"bbbb\"],"
                        + "\"threadIds\":[7,41]}");
    }

    @Test
    void aRenamedContactIsAnnouncedToThatUser() throws IOException {
        stream.subscribe(1L);
        stream.subscribe(2L);

        stream.onContactsChanged(new ContactsChangedEvent(1L, "ada@acme.com"));

        ArgumentCaptor<SseEmitter.SseEventBuilder> sent = ArgumentCaptor.forClass(SseEmitter.SseEventBuilder.class);
        verify(created.get(0)).send(sent.capture());
        assertThat(rendered(sent.getValue())).startsWith("event:contacts-changed\n")
                .contains("data:{\"email\":\"ada@acme.com\"}");
        verify(created.get(1), never()).send(any(SseEmitter.SseEventBuilder.class));
    }
}
