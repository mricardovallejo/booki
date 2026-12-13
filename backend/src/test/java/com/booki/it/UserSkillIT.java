package com.booki.it;

import com.booki.dto.AgentRequest;
import com.booki.dto.AgentResponse;
import com.booki.dto.MessageRequest;
import com.booki.dto.MessageResponse;
import com.booki.dto.SessionContextResponse;
import com.booki.dto.SessionRequest;
import com.booki.dto.SessionResponse;
import com.booki.dto.SkillResponse;
import com.booki.dto.SkillTemplateResponse;
import com.booki.dto.UserSkillRequest;
import com.booki.dto.UserSkillResponse;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.Message;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** User skills end to end (ADR-036): owned, text-only, frozen with the session that uses them. */
class UserSkillIT extends IntegrationTestBase {

    private static final ParameterizedTypeReference<List<SkillResponse>> LIST = new ParameterizedTypeReference<>() {
    };

    private static final String VOCABULARY = """
            ---
            name: Vocabulary
            command: /vocabulario
            kind: tool
            description: Key words of the pages.
            quick-action-label: {en: "Vocabulary", es: "Vocabulario"}
            ---
            VOCAB-INSTRUCTIONS: pick five key words.""";

    private ResponseEntity<UserSkillResponse> createSkill(AuthData user, String key, String content) {
        UserSkillRequest request = new UserSkillRequest();
        request.setKey(key);
        request.setContent(content);
        return rest.exchange("/api/skills", HttpMethod.POST, new HttpEntity<>(request, auth(user.token())),
                UserSkillResponse.class);
    }

    private List<SkillResponse> list(AuthData user) {
        return rest.exchange("/api/skills", HttpMethod.GET, new HttpEntity<>(auth(user.token())), LIST).getBody();
    }

    private AgentResponse createAgent(AuthData user, String content) {
        AgentRequest request = new AgentRequest();
        request.setContent(content);
        return rest.exchange("/api/agents", HttpMethod.POST, new HttpEntity<>(request, auth(user.token())),
                AgentResponse.class).getBody();
    }

    private Long createSession(AuthData user, Long documentId, Long agentId) {
        SessionRequest request = new SessionRequest();
        request.setDocumentId(documentId);
        request.setStartPage(1);
        request.setEndPage(2);
        request.setLanguage("en");
        request.setAiProvider("fake");
        request.setAgentId(agentId);
        return rest.exchange("/api/sessions", HttpMethod.POST, new HttpEntity<>(request, auth(user.token())),
                SessionResponse.class).getBody().getId();
    }

    @Test
    void aUserSkillIsListedAfterTheCoreOnesAndAlwaysText() {
        AuthData user = register();
        ResponseEntity<UserSkillResponse> created = createSkill(user, "vocabulary", VOCABULARY);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getBody().command()).isEqualTo("/vocabulario");

        List<SkillResponse> skills = list(user);
        assertThat(skills).extracting(SkillResponse::key)
                .containsExactly("explain", "summary", "mnemonic", "quiz", "discussion", "vocabulary");
        SkillResponse mine = skills.get(5);
        assertThat(mine.core()).isFalse();
        assertThat(mine.id()).isEqualTo(created.getBody().id());
        assertThat(mine.kind()).isEqualTo("text");
        assertThat(mine.quickActionLabel()).containsEntry("es", "Vocabulario");

        // Someone else sees only the core skills, and can't read it.
        AuthData other = register();
        assertThat(list(other)).hasSize(5);
        assertThat(rest.exchange("/api/skills/" + mine.id(), HttpMethod.GET, new HttpEntity<>(auth(other.token())),
                String.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void keysCantCollideAndAreDerivedFromTheNameWhenMissing() {
        AuthData user = register();
        assertThat(createSkill(user, "quiz", VOCABULARY).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(createSkill(user, "vocabulary", VOCABULARY).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(createSkill(user, "vocabulary", VOCABULARY).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        SkillTemplateResponse template = rest.exchange("/api/skills/template", HttpMethod.GET,
                new HttpEntity<>(auth(user.token())), SkillTemplateResponse.class).getBody();
        UserSkillResponse first = createSkill(user, null, template.content()).getBody();
        UserSkillResponse second = createSkill(user, null, template.content()).getBody();
        assertThat(first.key()).isEqualTo("my_skill");
        assertThat(second.key()).isEqualTo("my_skill_2");
    }

    @Test
    void anAgentUsesItsOwnersSkillFrozenWithTheSession() {
        AuthData user = register();
        Long skillId = createSkill(user, "vocabulary", VOCABULARY).getBody().id();
        AgentResponse teacher = createAgent(user, """
                ---
                name: Language teacher
                fixed-skills: [vocabulary]
                skills: [explain, vocabulary]
                ---
                Teach the language of the document.""");
        Long sessionId = createSession(user, uploadThreePageDocument(user), teacher.id());

        SessionResponse session = rest.exchange("/api/sessions/" + sessionId, HttpMethod.GET,
                new HttpEntity<>(auth(user.token())), SessionResponse.class).getBody();
        assertThat(session.getSkills()).containsExactly("explain", "vocabulary");

        // The skill is deleted: the running session keeps its frozen copy.
        rest.exchange("/api/skills/" + skillId, HttpMethod.DELETE, new HttpEntity<>(auth(user.token())), Void.class);

        SessionContextResponse context = rest.exchange("/api/sessions/" + sessionId + "/context", HttpMethod.GET,
                new HttpEntity<>(auth(user.token())), SessionContextResponse.class).getBody();
        assertThat(context.fixedSkills()).extracting(SkillResponse::key).containsExactly("vocabulary");

        fakeChat.clear();
        MessageRequest message = new MessageRequest();
        message.setMessage("Teach me words");
        message.setPageStart(1);
        message.setPageEnd(2);
        message.setSkill("vocabulary");
        ResponseEntity<MessageResponse> reply = rest.exchange("/api/sessions/" + sessionId + "/messages",
                HttpMethod.POST, new HttpEntity<>(message, auth(user.token())), MessageResponse.class);
        assertThat(reply.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(reply.getBody().getSkill()).isEqualTo("vocabulary");

        List<Message> sent = fakeChat.prompts().get(0).getInstructions();
        assertThat(sent.get(0).getText()).contains("VOCAB-INSTRUCTIONS").doesNotContain("- quiz:");
    }

    @Test
    void aSkillTheAgentDoesntHaveIsRejected() {
        AuthData user = register();
        AgentResponse narrow = createAgent(user, "---\nname: Narrow\nskills: [explain]\n---\nOnly explains.");
        Long sessionId = createSession(user, uploadThreePageDocument(user), narrow.id());

        MessageRequest message = new MessageRequest();
        message.setMessage("Quiz me");
        message.setPageStart(1);
        message.setPageEnd(2);
        message.setSkill("quiz");
        assertThat(rest.exchange("/api/sessions/" + sessionId + "/messages", HttpMethod.POST,
                new HttpEntity<>(message, auth(user.token())), String.class).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
