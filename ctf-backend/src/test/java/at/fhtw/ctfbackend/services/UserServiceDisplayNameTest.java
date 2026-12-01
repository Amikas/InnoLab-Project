package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.entity.UserEntity;
import at.fhtw.ctfbackend.repository.UserRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserServiceDisplayNameTest {

    @Mock
    private UserRepository userRepository;

    private UserService userService;

    @BeforeEach
    void setUp() {
        userService = new UserService(userRepository, List.of());
        when(userRepository.save(any(UserEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void ldapNameReplacesTheUsernamePlaceholder() {
        UserEntity existing = user("if24b120", "if24b120");
        when(userRepository.findByUsername("if24b120")).thenReturn(Optional.of(existing));

        assertEquals("Max Mustermann",
                userService.ensureUserExistsForLogin("if24b120", "Max Mustermann").getDisplayName());
    }

    @Test
    void adminSetNameSurvivesLaterLogins() {
        UserEntity existing = user("if24b120", "Chosen Name");
        when(userRepository.findByUsername("if24b120")).thenReturn(Optional.of(existing));

        assertEquals("Chosen Name",
                userService.ensureUserExistsForLogin("if24b120", "Max Mustermann").getDisplayName());
    }

    @Test
    void missingLdapNameKeepsTheUsername() {
        UserEntity existing = user("if24b120", "if24b120");
        when(userRepository.findByUsername("if24b120")).thenReturn(Optional.of(existing));

        assertEquals("if24b120",
                userService.ensureUserExistsForLogin("if24b120", null).getDisplayName());
    }

    @Test
    void newUserIsCreatedWithTheLdapName() {
        when(userRepository.findByUsername("if24b120")).thenReturn(Optional.empty());

        UserEntity created = userService.ensureUserExistsForLogin("if24b120", "Max Mustermann");

        assertEquals("if24b120", created.getUsername());
        assertEquals("Max Mustermann", created.getDisplayName());
    }

    private UserEntity user(String username, String displayName) {
        return UserEntity.builder()
                .id(1L)
                .username(username)
                .displayName(displayName)
                .isActive(true)
                .build();
    }
}
