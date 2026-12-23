package com.emailmessenger.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The same cases as the mobile app's {@code conversation_labels_test.dart} (docs/API.md §4). */
class ConversationLabelsTest {

    @Test
    void initialsAreTheFirstCharactersOfTwoWordsElseOfTheAddress() {
        assertThat(ConversationLabels.initials("ada lovelace", "x@y.com")).isEqualTo("AL");
        assertThat(ConversationLabels.initials("Ada", null)).isEqualTo("A");
        assertThat(ConversationLabels.initials("  ", "bob@acme.com")).isEqualTo("B");
        assertThat(ConversationLabels.initials(null, " ")).isEqualTo("?");
    }

    @Test
    void initialsNeverCutAnEmojiInHalf() {
        assertThat(ConversationLabels.initials("🌻 mum", null)).isEqualTo("🌻M");
        assertThat(ConversationLabels.initials("🌻", null)).isEqualTo("🌻");
    }
}
