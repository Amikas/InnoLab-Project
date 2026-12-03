package at.fhtw.ctfbackend.controller;

import at.fhtw.ctfbackend.entity.HintReveal;
import at.fhtw.ctfbackend.repository.HintRevealRepository;
import at.fhtw.ctfbackend.services.HintService;
import at.fhtw.ctfbackend.services.SolveService;
import at.fhtw.ctfbackend.services.UserService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/hints")
public class HintController {

    private final HintService hintService;
    private final HintRevealRepository hintRevealRepository;
    private final UserService userService;
    private final SolveService solveService;

    public HintController(HintService hintService, HintRevealRepository hintRevealRepository, UserService userService,
                          SolveService solveService) {
        this.hintService = hintService;
        this.hintRevealRepository = hintRevealRepository;
        this.userService = userService;
        this.solveService = solveService;
    }

    /**
     * POST /api/hints/reveal
     * Reveals a hint for the logged-in user.
     * Body: { "challengeId": "crypto-101", "hintIndex": 0 }
     */
    @PostMapping("/reveal")
    public ResponseEntity<Map<String, Object>> revealHint(
            Authentication auth,
            @RequestParam(defaultValue = "en") String locale,
            @RequestBody Map<String, Object> body) {

        String username = auth.getName();
        String challengeId = (String) body.get("challengeId");
        int hintIndex = (int) body.get("hintIndex");

        try {
            String hintText = hintService.revealHint(username, challengeId, hintIndex, "de".equals(locale));
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of(
                    "status", "success",
                    "hintText", hintText
            ));
        } catch (RuntimeException e) {
            String message = e.getMessage();

            // Time-lock: tell the frontend exactly when the hint unlocks
            if (message != null && message.startsWith("LOCKED_UNTIL:")) {
                String unlockTime = message.replace("LOCKED_UNTIL:", "");
                return ResponseEntity.status(423).body(Map.of(
                        "status", "locked",
                        "unlocksAt", unlockTime
                ));
            }

            return ResponseEntity.badRequest().body(Map.of(
                    "status", "error",
                    "message", message
            ));
        }
    }

    /**
     * GET /api/hints/status/{challengeId}
     * Returns which hints the user has already revealed, and when the next one unlocks.
     * The frontend uses this to show the correct state on page load.
     */
    @GetMapping("/status/{challengeId}")
    public ResponseEntity<Map<String, Object>> getHintStatus(
            Authentication auth,
            @PathVariable String challengeId,
            @RequestParam(defaultValue = "en") String locale) {

        String username = auth.getName();
        List<HintReveal> reveals = hintRevealRepository.findByUserAndChallengeId(
                userService.getRequiredUser(username),
                challengeId
        );

        // Build a list of revealed hint indexes
        List<Integer> revealedIndexes = new ArrayList<>();
        Map<Integer, String> visibleHints = new HashMap<>();
        List<String> hints = hintService.getHints(challengeId, "de".equals(locale));
        LocalDateTime lastRevealedAt = null;

        for (HintReveal reveal : reveals) {
            revealedIndexes.add(reveal.getHintIndex());
            if (reveal.getHintIndex() >= 0 && reveal.getHintIndex() < hints.size()) {
                visibleHints.put(reveal.getHintIndex(), hints.get(reveal.getHintIndex()));
            }
            if (lastRevealedAt == null || reveal.getRevealedAt().isAfter(lastRevealedAt)) {
                lastRevealedAt = reveal.getRevealedAt();
            }
        }

        // Calculate when the next hint unlocks (1 minute after the last reveal)
        String nextUnlocksAt = null;
        if (lastRevealedAt != null) {
            nextUnlocksAt = lastRevealedAt.plusSeconds(60).toString();
        }

        if (solveService.hasUserSolvedChallenge(username, challengeId)) {
            for (int index = 0; index < hints.size(); index++) {
                visibleHints.put(index, hints.get(index));
            }
        }

        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of(
                "revealedIndexes", revealedIndexes,
                "visibleHints", visibleHints,
                "nextUnlocksAt", nextUnlocksAt != null ? nextUnlocksAt : ""
        ));
    }
}
