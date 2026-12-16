package com.paypulse.backend.security;

import com.paypulse.backend.identity.domain.Role;
import com.paypulse.backend.identity.domain.User;
import com.paypulse.backend.identity.repo.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AppUserDetailsServiceTest {

    @Test
    void trimsAndLowercasesEmailBeforeLookup() {
        UserRepository repo = mock(UserRepository.class);
        User agent = new User();
        agent.setId(UUID.randomUUID());
        agent.setEmail("agent1@paypulse.dev");
        agent.setFullName("Field Agent One");
        agent.setPasswordHash("hash");
        agent.setRole(Role.FIELD_AGENT);
        agent.setActive(true);
        when(repo.findByEmailIgnoreCase("agent1@paypulse.dev")).thenReturn(Optional.of(agent));

        AppUserDetailsService service = new AppUserDetailsService(repo);
        UserDetails details = service.loadUserByUsername("  Agent1@PayPulse.dev ");

        verify(repo).findByEmailIgnoreCase("agent1@paypulse.dev");
        assertThat(details.getUsername()).isEqualTo("agent1@paypulse.dev");
        assertThat(details.isEnabled()).isTrue();
    }
}
