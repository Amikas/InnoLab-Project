package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.entity.ChallengeEntity;
import at.fhtw.ctfbackend.entity.HintReveal;
import at.fhtw.ctfbackend.entity.UserEntity;
import at.fhtw.ctfbackend.repository.ChallengeRepository;
import at.fhtw.ctfbackend.repository.HintRevealRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
public class HintService {

    private static final Logger logger = LoggerFactory.getLogger(HintService.class);

    // Penalties per hint index: Hint 0 = 10%, Hint 1 = 20%, Hint 2 = 25%
    private static final int[] HINT_PENALTIES = {10, 20, 25};

    // How many seconds a user must wait before unlocking the next hint
    private static final int LOCK_SECONDS = 60;

    private final HintRevealRepository hintRevealRepository;
    private final ChallengeRepository challengeRepository;
    private final UserService userService;
    private final OnboardingProgressService onboardingProgressService;

    public HintService(HintRevealRepository hintRevealRepository, ChallengeRepository challengeRepository,
            UserService userService, OnboardingProgressService onboardingProgressService) {
        this.hintRevealRepository = hintRevealRepository;
        this.challengeRepository = challengeRepository;
        this.userService = userService;
        this.onboardingProgressService = onboardingProgressService;
    }

    /**
     * Reveals a hint for a user.
     * Returns the hint text if successful
     */
    public String revealHint(String username, String challengeId, int hintIndex, boolean german) {
        UserEntity user = userService.getRequiredUser(username);
        ChallengeEntity challenge = challengeRepository.findById(challengeId)
                .orElseThrow(() -> new RuntimeException("Challenge not found: " + challengeId));

        // Parse hints from the challenge
        List<String> hints = localizedHints(challenge, german);

        if (hintIndex < 0 || hintIndex >= hints.size()) {
            throw new RuntimeException("Invalid hint index");
        }

        // Check if user already revealed this hint
        Optional<HintReveal> existing = hintRevealRepository
                .findByUserAndChallengeIdAndHintIndex(user, challengeId, hintIndex);
        if (existing.isPresent()) {
            // Already revealed — just return the text again
            return hints.get(hintIndex);
        }

        // Check time lock: the previous hint must have been revealed at least LOCK_SECONDS ago
        if (hintIndex > 0) {
            Optional<HintReveal> previousReveal = hintRevealRepository
                    .findByUserAndChallengeIdAndHintIndex(user, challengeId, hintIndex - 1);

            if (previousReveal.isEmpty()) {
                throw new RuntimeException("You must reveal the previous hint first");
            }

            LocalDateTime unlockTime = previousReveal.get().getRevealedAt().plusSeconds(LOCK_SECONDS);
            if (LocalDateTime.now().isBefore(unlockTime)) {
                throw new RuntimeException("LOCKED_UNTIL:" + unlockTime);
            }
        }

        // All checks passed — save the reveal and return the hint text
        HintReveal reveal = new HintReveal(user, challenge, hintIndex);
        hintRevealRepository.save(reveal);
        markHintsStep(username);

        return hints.get(hintIndex);
    }

    public List<String> getHints(String challengeId, boolean german) {
        return challengeRepository.findById(challengeId)
                .map(challenge -> localizedHints(challenge, german))
                .orElseGet(List::of);
    }

    private List<String> localizedHints(ChallengeEntity challenge, boolean german) {
        List<String> english = parseHints(challenge.getHintsJson());
        List<String> germanHints = parseHints(challenge.getHintsJsonDe());
        List<String> preferred = german ? germanHints : english;
        List<String> fallback = german ? english : germanHints;
        List<String> hints = new ArrayList<>();
        for (int index = 0; index < Math.max(preferred.size(), fallback.size()); index++) {
            String text = index < preferred.size() ? preferred.get(index) : null;
            if (text == null || text.isBlank()) {
                text = index < fallback.size() ? fallback.get(index) : "";
            }
            hints.add(text == null ? "" : text);
        }
        return hints;
    }

    private void markHintsStep(String username) {
        try {
            onboardingProgressService.markStep(username, OnboardingStep.HINTS);
        } catch (Exception e) {
            // Onboarding progress must never break hint reveals.
            logger.debug("Failed to mark hints onboarding step for user {}: {}",
                    username, e.getMessage());
        }
    }

    /**
     * Returns how many percent of points should be deducted for a user on a challenge.
     * Called at flag-submit time.
     */
    public int calculatePenaltyPercent(String username, String challengeId) {
        UserEntity user = userService.getRequiredUser(username);
        List<HintReveal> reveals = hintRevealRepository
                .findByUserAndChallengeId(user, challengeId);

        int totalPenalty = 0;
        for (HintReveal reveal : reveals) {
            int index = reveal.getHintIndex();
            if (index < HINT_PENALTIES.length) {
                totalPenalty += HINT_PENALTIES[index];
            }
        }

        // Cap at 100% just in case
        return Math.min(totalPenalty, 100);
    }

    /**
     * Parses the hints JSON string from the challenge into a plain Java list.
     * The hints are stored as a JSON array like: ["Hint 1 text", "Hint 2 text"]
     */
    private List<String> parseHints(String hintsJson) {
        if (hintsJson == null || hintsJson.isBlank()) {
            return List.of();
        }
        try {
            ObjectMapper mapper = new ObjectMapper();
            List<String> hints = mapper.readValue(hintsJson, new TypeReference<List<String>>() {});
            return hints == null ? List.of() : hints;
        } catch (Exception e) {
            return List.of();
        }
    }
}
