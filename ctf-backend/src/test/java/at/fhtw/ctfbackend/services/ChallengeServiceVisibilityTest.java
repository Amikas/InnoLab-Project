package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.entity.ChallengeEntity;
import at.fhtw.ctfbackend.repository.ChallengeRepository;
import at.fhtw.ctfbackend.repository.HintRevealRepository;
import at.fhtw.ctfbackend.repository.SolveRepository;
import at.fhtw.ctfbackend.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ChallengeServiceVisibilityTest {

    @Test
    void publicListAndDetailReturnOnlyTheHintCountAndNoStorageMetadata() {
        var repo = mock(ChallengeRepository.class);
        var challenge = ChallengeEntity.builder()
                .id("example")
                .hintsJson("[\"First hint\"]")
                .hintsJsonDe("[\"Erster Hinweis\", \"Zweiter Hinweis\"]")
                .challengeFolderPath("/opt/example")
                .dockerFilesJson("{\"Dockerfile\":\"text\"}")
                .build();
        when(repo.findById("example")).thenReturn(Optional.of(challenge));
        when(repo.findAll()).thenReturn(List.of(challenge));
        var service = new ChallengeService(repo, mock(ChallengeFileStorageService.class),
                mock(SolveRepository.class), mock(HintRevealRepository.class),
                mock(EnvironmentService.class), mock(UserRepository.class));
        var mapper = new ObjectMapper();

        for (var dto : List.of(service.getChallengeById("example"), service.listAll().getFirst())) {
            JsonNode json = mapper.valueToTree(dto);
            assertEquals(2, json.get("hintCount").asInt());
            assertFalse(json.has("hints"));
            assertFalse(json.has("hintsDe"));
            assertFalse(json.has("challengeFolderPath"));
            assertFalse(json.has("dockerFilesJson"));
        }
    }

    @Test
    void adminDetailIncludesTheStoredHints() {
        var repo = mock(ChallengeRepository.class);
        var challenge = ChallengeEntity.builder()
                .id("example")
                .hintsJson("[\"First hint\"]")
                .hintsJsonDe("[\"Erster Hinweis\", \"Zweiter Hinweis\"]")
                .build();
        when(repo.findById("example")).thenReturn(Optional.of(challenge));
        var service = new ChallengeService(repo, mock(ChallengeFileStorageService.class),
                mock(SolveRepository.class), mock(HintRevealRepository.class),
                mock(EnvironmentService.class), mock(UserRepository.class));

        var dto = service.getChallengeForAdmin("example");

        assertEquals(List.of("First hint"), List.of(dto.getHints()));
        assertEquals(List.of("Erster Hinweis", "Zweiter Hinweis"), List.of(dto.getHintsDe()));
    }
}
