package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.controller.AdminStateConflictException;
import at.fhtw.ctfbackend.dto.UserAdminUpdateDto;
import at.fhtw.ctfbackend.entity.UserEntity;
import at.fhtw.ctfbackend.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final List<String> bootstrapAdminUsers;

    public UserService(
        UserRepository userRepository,
        @Value("${app.auth.admin-users:if24b241,if24b234}") List<
            String
        > bootstrapAdminUsers
    ) {
        this.userRepository = userRepository;
        this.bootstrapAdminUsers = bootstrapAdminUsers
            .stream()
            .map(this::normalizeUsername)
            .toList();
    }

    public String normalizeUsername(String username) {
        if (username == null) {
            return "";
        }

        String normalized = username.trim();

        if (normalized.startsWith("uid=") && normalized.contains(",")) {
            int uidStart = "uid=".length();
            int uidEnd = normalized.indexOf(',');
            if (uidEnd > uidStart) {
                normalized = normalized.substring(uidStart, uidEnd);
            }
        }

        int atIndex = normalized.indexOf('@');
        if (atIndex > 0) {
            normalized = normalized.substring(0, atIndex);
        }

        return normalized.toLowerCase(Locale.ROOT);
    }

    @Transactional
    public UserEntity ensureUserExistsForLogin(String rawUsername) {
        return ensureUserExistsForLogin(rawUsername, null);
    }

    @Transactional
    public UserEntity ensureUserExistsForLogin(String rawUsername, String fullName) {
        String username = normalizeUsername(rawUsername);
        String directoryName = fullName == null ? "" : fullName.trim();

        UserEntity user = userRepository
            .findByUsername(username)
            .orElseGet(() ->
                userRepository.save(
                    UserEntity.builder()
                        .username(username)
                        .email(username + "@technikum-wien.at")
                        .displayName(
                            directoryName.isEmpty() ? username : directoryName
                        )
                        .isAdmin(bootstrapAdminUsers.contains(username))
                        .isActive(true)
                        .build()
                )
            );

        if (user.getEmail() == null || user.getEmail().isBlank()) {
            user.setEmail(user.getUsername() + "@technikum-wien.at");
        }
        // Only the username placeholder is refreshed from LDAP; names an admin
        // set (and any future self-service name) survive later logins.
        String currentName = user.getDisplayName();
        if (currentName == null || currentName.isBlank()) {
            user.setDisplayName(
                directoryName.isEmpty() ? user.getUsername() : directoryName
            );
        } else if (
            !directoryName.isEmpty() &&
            currentName.equalsIgnoreCase(user.getUsername())
        ) {
            user.setDisplayName(directoryName);
        }

        return userRepository.save(user);
    }

    @Transactional
    public UserEntity markSuccessfulLogin(UserEntity user) {
        user.setLastLoginAt(LocalDateTime.now());
        return userRepository.save(user);
    }

    public Optional<UserEntity> findByUsername(String rawUsername) {
        return userRepository.findByUsername(normalizeUsername(rawUsername));
    }

    public UserEntity getRequiredUser(String rawUsername) {
        return findByUsername(rawUsername).orElseThrow(() ->
            new IllegalArgumentException("User not found: " + rawUsername)
        );
    }

    public List<UserEntity> getAllUsers() {
        return userRepository
            .findAll()
            .stream()
            .sorted((left, right) ->
                left.getUsername().compareToIgnoreCase(right.getUsername())
            )
            .toList();
    }

    public Optional<UserEntity> getUserById(Long id) {
        return userRepository.findById(id);
    }

    @Transactional
    public UserEntity updateUser(
        Long id,
        UserAdminUpdateDto updateDto,
        String actingUsername
    ) {
        UserEntity user = userRepository
            .findById(id)
            .orElseThrow(() ->
                new IllegalArgumentException("User not found: " + id)
            );

        String targetUsername = normalizeUsername(user.getUsername());
        String actingNormalized = normalizeUsername(actingUsername);
        boolean isSelfEdit = targetUsername.equals(actingNormalized);

        if (updateDto.getEmail() != null) {
            String email = updateDto.getEmail().trim();
            user.setEmail(email.isEmpty() ? null : email);
        }

        if (updateDto.getDisplayName() != null) {
            String displayName = updateDto.getDisplayName().trim();
            user.setDisplayName(
                displayName.isEmpty() ? user.getUsername() : displayName
            );
        }

        if (updateDto.getIsAdmin() != null) {
            boolean currentlyAdmin = Boolean.TRUE.equals(user.getIsAdmin());
            boolean willBeAdmin = updateDto.getIsAdmin();

            if (currentlyAdmin && !willBeAdmin) {
                if (isSelfEdit) {
                    throw new AdminStateConflictException(
                        "Cannot demote yourself"
                    );
                }
                enforceNotLastActiveAdmin();
            }

            user.setIsAdmin(willBeAdmin);
        }

        if (updateDto.getIsActive() != null) {
            boolean currentlyActive = Boolean.TRUE.equals(user.getIsActive());
            boolean willBeActive = updateDto.getIsActive();

            if (currentlyActive && !willBeActive) {
                if (isSelfEdit) {
                    throw new AdminStateConflictException(
                        "Cannot deactivate yourself"
                    );
                }

                if (Boolean.TRUE.equals(user.getIsAdmin())) {
                    enforceNotLastActiveAdmin();
                }
            }

            user.setIsActive(willBeActive);
        }

        return userRepository.save(user);
    }

    private void enforceNotLastActiveAdmin() {
        long activeAdminCount = userRepository.countByIsAdminTrueAndIsActiveTrue();
        if (activeAdminCount <= 1) {
            throw new AdminStateConflictException(
                "Cannot remove the last active administrator"
            );
        }
    }
}
