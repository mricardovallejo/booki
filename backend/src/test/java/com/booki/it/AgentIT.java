package com.booki.it;

import com.booki.dto.AgentRequest;
import com.booki.dto.AgentResponse;
import com.booki.dto.AgentSummaryResponse;
import com.booki.dto.AgentTemplateResponse;
import com.booki.dto.SetDefaultAgentRequest;
import com.booki.dto.SkillResponse;
import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** /api/agents end to end (ADR-035): BooKI is listed, default and untouchable; users own the rest. */
class AgentIT extends IntegrationTestBase {

    private static final ParameterizedTypeReference<List<AgentSummaryResponse>> LIST = new ParameterizedTypeReference<>() {
    };
    private static final ParameterizedTypeReference<Map<String, String>> ERROR = new ParameterizedTypeReference<>() {
    };

    private List<AgentSummaryResponse> list(AuthData user) {
        return rest.exchange("/api/agents", HttpMethod.GET, new HttpEntity<>(auth(user.token())), LIST).getBody();
    }

    private AgentResponse create(AuthData user, String name, String content) {
        AgentRequest request = new AgentRequest();
        request.setName(name);
        request.setContent(content);
        ResponseEntity<AgentResponse> response = rest.exchange("/api/agents", HttpMethod.POST,
                new HttpEntity<>(request, auth(user.token())), AgentResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return response.getBody();
    }

    @Test
    void newAccountSeesOnlyBookiAsDefaultWithPrivateContent() {
        AuthData user = register();

        List<AgentSummaryResponse> agents = list(user);
        assertThat(agents).hasSize(1);
        AgentSummaryResponse booki = agents.get(0);
        assertThat(booki.id()).isZero();
        assertThat(booki.name()).isEqualTo("BooKI");
        assertThat(booki.system()).isTrue();
        assertThat(booki.isDefault()).isTrue();
        assertThat(booki.fixedSkills()).containsExactly("discussion", "explain");

        AgentResponse detail = rest.exchange("/api/agents/0", HttpMethod.GET,
                new HttpEntity<>(auth(user.token())), AgentResponse.class).getBody();
        assertThat(detail.content()).isNull();
    }

    @Test
    void createFromTemplateParsesFrontmatterAndCapsLength() {
        AuthData user = register();

        AgentTemplateResponse template = rest.exchange("/api/agents/template", HttpMethod.GET,
                new HttpEntity<>(auth(user.token())), AgentTemplateResponse.class).getBody();
        assertThat(template.maxChars()).isEqualTo(4000);

        AgentResponse fromTemplate = create(user, null, null);
        assertThat(fromTemplate.name()).isEqualTo("My agent");
        assertThat(fromTemplate.content()).isEqualTo(template.content());

        AgentResponse coach = create(user, null, """
                ---
                name: Exam coach
                fixed-skills: [quiz, explain, nonsense, quiz]
                ---
                Direct and encouraging.
                """);
        assertThat(coach.name()).isEqualTo("Exam coach");
        assertThat(coach.fixedSkills()).containsExactly("explain", "quiz");

        AgentRequest tooLong = new AgentRequest();
        tooLong.setContent("x".repeat(4001));
        ResponseEntity<Map<String, String>> rejected = rest.exchange("/api/agents", HttpMethod.POST,
                new HttpEntity<>(tooLong, auth(user.token())), ERROR);
        assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void bookiCannotBeEditedDuplicatedOrDeleted() {
        AuthData user = register();
        AgentRequest edit = new AgentRequest();
        edit.setContent("---\nname: Hacked\n---\n");

        assertThat(rest.exchange("/api/agents/0", HttpMethod.PATCH,
                new HttpEntity<>(edit, auth(user.token())), ERROR).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(rest.exchange("/api/agents/0/duplicate", HttpMethod.POST,
                new HttpEntity<>(auth(user.token())), ERROR).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(rest.exchange("/api/agents/0", HttpMethod.DELETE,
                new HttpEntity<>(auth(user.token())), ERROR).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void agentsArePrivateToTheirOwner() {
        AuthData owner = register();
        AuthData other = register();
        AgentResponse mine = create(owner, "Mine", null);

        assertThat(rest.exchange("/api/agents/" + mine.id(), HttpMethod.GET,
                new HttpEntity<>(auth(other.token())), ERROR).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(rest.exchange("/api/agents/" + mine.id() + "/duplicate", HttpMethod.POST,
                new HttpEntity<>(auth(other.token())), ERROR).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(list(other)).extracting(AgentSummaryResponse::name).containsExactly("BooKI");
    }

    @Test
    void updateDuplicateDefaultAndDeleteFallBackToBooki() {
        AuthData user = register();
        AgentResponse agent = create(user, "Coach", null);

        AgentRequest edit = new AgentRequest();
        edit.setContent("---\nfixed-skills: [mnemonic]\n---\nShort answers.");
        AgentResponse updated = rest.exchange("/api/agents/" + agent.id(), HttpMethod.PATCH,
                new HttpEntity<>(edit, auth(user.token())), AgentResponse.class).getBody();
        assertThat(updated.fixedSkills()).containsExactly("mnemonic");
        assertThat(updated.name()).isEqualTo("Coach");

        AgentResponse copy = rest.exchange("/api/agents/" + agent.id() + "/duplicate", HttpMethod.POST,
                new HttpEntity<>(auth(user.token())), AgentResponse.class).getBody();
        assertThat(copy.name()).isEqualTo("Coach (copy)");
        assertThat(copy.content()).isEqualTo(updated.content());

        SetDefaultAgentRequest pick = new SetDefaultAgentRequest();
        pick.setAgentId(agent.id());
        List<AgentSummaryResponse> afterPick = rest.exchange("/api/agents/default", HttpMethod.PUT,
                new HttpEntity<>(pick, auth(user.token())), LIST).getBody();
        assertThat(afterPick).filteredOn(AgentSummaryResponse::isDefault)
                .extracting(AgentSummaryResponse::id).containsExactly(agent.id());

        assertThat(rest.exchange("/api/agents/" + agent.id(), HttpMethod.DELETE,
                new HttpEntity<>(auth(user.token())), Void.class).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(list(user)).filteredOn(AgentSummaryResponse::isDefault)
                .extracting(AgentSummaryResponse::name).containsExactly("BooKI");
    }

    @Test
    void skillsAreListedWithoutTheirInstructions() {
        AuthData user = register();
        List<SkillResponse> skills = rest.exchange("/api/skills", HttpMethod.GET, new HttpEntity<>(auth(user.token())),
                new ParameterizedTypeReference<List<SkillResponse>>() {
                }).getBody();
        assertThat(skills).extracting(SkillResponse::key).containsExactly("explain", "summary", "mnemonic", "quiz", "discussion");
        assertThat(skills).extracting(SkillResponse::command)
                .containsExactly("/explicar", "/resumen", "/mnemotecnia", "/quiz", "/discutir");
    }
}
