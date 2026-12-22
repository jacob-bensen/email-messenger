package com.emailmessenger.repository;

import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
class ParticipantRepositoryTest {

    @Autowired ParticipantRepository repo;
    @Autowired UserRepository users;

    private User owner;
    private User other;

    @BeforeEach
    void setUp() {
        owner = users.save(new User("participants-a@example.com", "h", null));
        other = users.save(new User("participants-b@example.com", "h", null));
    }

    @Test
    void theSameAddressIsASeparateParticipantPerOwner() {
        repo.saveAndFlush(new Participant(owner, "alice@example.com", "Alice Smith"));
        assertThat(repo.findByOwnerAndEmail(other, "alice@example.com")).isEmpty();

        repo.saveAndFlush(new Participant(other, "alice@example.com", "Mum"));

        Participant found = repo.findByOwnerAndEmail(owner, "alice@example.com").orElseThrow();
        assertThat(found.getDisplayName()).isEqualTo("Alice Smith");
        assertThat(found.getCreatedAt()).isNotNull();
        assertThat(repo.findByOwnerAndEmail(other, "alice@example.com").orElseThrow().getDisplayName())
                .isEqualTo("Mum");
    }

    @Test
    void emailIsUniqueWithinAnOwner() {
        repo.saveAndFlush(new Participant(owner, "carol@example.com", "Carol"));

        assertThatThrownBy(() -> repo.saveAndFlush(new Participant(owner, "carol@example.com", "Carol2")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
