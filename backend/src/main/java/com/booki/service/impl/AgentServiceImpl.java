package com.booki.service.impl;

import com.booki.agent.AgentMarkdown;
import com.booki.agent.Skill;
import com.booki.agent.SkillCatalog;
import com.booki.agent.SkillMarkdown;
import com.booki.agent.SnapshotSkills;
import com.booki.agent.SystemAgents;
import com.booki.domain.Agent;
import com.booki.domain.AgentSnapshot;
import com.booki.domain.Session;
import com.booki.domain.SkillKey;
import com.booki.domain.User;
import com.booki.domain.UserSkill;
import com.booki.dto.AgentRequest;
import com.booki.dto.AgentResponse;
import com.booki.dto.AgentSummaryResponse;
import com.booki.dto.AgentTemplateResponse;
import com.booki.repository.AgentRepository;
import com.booki.repository.SessionRepository;
import com.booki.repository.UserRepository;
import com.booki.repository.UserSkillRepository;
import com.booki.service.AgentService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AgentServiceImpl implements AgentService {

    static final String DEFAULT_NAME = "My agent";

    private final AgentRepository agentRepository;
    private final UserRepository userRepository;
    private final SessionRepository sessionRepository;
    private final SystemAgents systemAgents;
    private final SkillCatalog skillCatalog;
    private final UserSkillRepository userSkillRepository;

    @Override
    @Transactional(readOnly = true)
    public List<AgentSummaryResponse> list(Long userId) {
        Long defaultId = defaultIdOf(user(userId));
        List<AgentSummaryResponse> result = new ArrayList<>();
        result.add(bookiSummary(defaultId));
        Set<String> mine = userSkillKeys(userId);
        agentRepository.findByUserIdOrderByIdAsc(userId)
                .forEach(a -> result.add(summary(a, defaultId, mine)));
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public AgentResponse get(Long userId, Long agentId) {
        Long defaultId = defaultIdOf(user(userId));
        if (SystemAgents.isBooki(agentId)) {
            AgentSummaryResponse b = bookiSummary(defaultId);
            // BooKI's instructions stay private.
            return new AgentResponse(b.id(), b.name(), true, b.isDefault(), b.fixedSkills(), b.updatedAt(), null);
        }
        Agent agent = agentRepository.findByIdAndUserId(agentId, userId)
                .orElseThrow(() -> new NoSuchElementException("Agent not found"));
        return full(agent, defaultId);
    }

    @Override
    public AgentTemplateResponse template() {
        return new AgentTemplateResponse(systemAgents.template(), AgentMarkdown.MAX_CHARS);
    }

    @Override
    @Transactional
    public AgentResponse create(Long userId, AgentRequest request) {
        User user = user(userId);
        String content = request.getContent() != null ? request.getContent() : systemAgents.template();
        Agent agent = newAgent(user, request.getName(), content);
        return full(agentRepository.save(agent), defaultIdOf(user));
    }

    @Override
    @Transactional
    public AgentResponse duplicate(Long userId, Long agentId) {
        User user = user(userId);
        Agent source = owned(userId, agentId, "Only your own agents can be duplicated.");
        Agent copy = newAgent(user, truncate(source.getName() + " (copy)"), source.getContent());
        return full(agentRepository.save(copy), defaultIdOf(user));
    }

    @Override
    @Transactional
    public AgentResponse update(Long userId, Long agentId, AgentRequest request) {
        Agent agent = owned(userId, agentId, "This agent cannot be edited.");
        if (request.getContent() != null) {
            AgentMarkdown.validate(request.getContent());
            agent.setContent(request.getContent());
            agent.setFixedSkills(AgentMarkdown.parse(request.getContent()).fixedSkillsColumn());
        }
        if (request.getName() != null && !request.getName().isBlank()) {
            agent.setName(request.getName().trim());
        }
        // saveAndFlush so @UpdateTimestamp is filled in before we map the response.
        return full(agentRepository.saveAndFlush(agent), defaultIdOf(user(userId)));
    }

    @Override
    @Transactional
    public void delete(Long userId, Long agentId) {
        Agent agent = owned(userId, agentId, "This agent cannot be deleted.");
        User user = user(userId);
        if (agent.getId().equals(defaultIdOf(user))) {
            // The FK would do it too (ON DELETE SET NULL); doing it here keeps the
            // managed User consistent within this transaction.
            user.setDefaultAgent(null);
        }
        // Sessions keep their snapshot; only their link back to the agent goes.
        sessionRepository.unlinkAgent(agent.getId());
        agentRepository.delete(agent);
    }

    @Override
    @Transactional
    public List<AgentSummaryResponse> setDefault(Long userId, Long agentId) {
        User user = user(userId);
        if (SystemAgents.isBooki(agentId)) {
            user.setDefaultAgent(null);
        } else {
            Agent agent = agentRepository.findByIdAndUserId(agentId, userId)
                    .orElseThrow(() -> new NoSuchElementException("Agent not found"));
            user.setDefaultAgent(agent);
        }
        userRepository.save(user);
        return list(userId);
    }

    @Override
    @Transactional(readOnly = true)
    public AgentSnapshot snapshotForNewSession(Long userId, Long requestedAgentId) {
        Instant now = Instant.now();
        if (requestedAgentId != null) {
            if (SystemAgents.isBooki(requestedAgentId)) {
                return bookiSnapshot(now);
            }
            Agent requested = agentRepository.findByIdAndUserId(requestedAgentId, userId)
                    .orElseThrow(() -> new NoSuchElementException("Agent not found"));
            return snapshotOf(requested, now);
        }
        Agent userDefault = user(userId).getDefaultAgent();
        return userDefault != null ? snapshotOf(userDefault, now) : bookiSnapshot(now);
    }

    @Override
    public AgentSnapshot effectiveSnapshot(Session session) {
        AgentSnapshot snapshot = session.getAgent();
        if (snapshot == null || snapshot.getName() == null) {
            return bookiSnapshot(session.getCreatedAt());
        }
        if (snapshot.isSystem() && snapshot.getContent() == null) {
            return new AgentSnapshot(null, snapshot.getName(), true, systemAgents.bookiContent(),
                    snapshot.getFixedSkills(), snapshot.getSnapshotAt());
        }
        return snapshot;
    }

    private AgentSnapshot bookiSnapshot(Instant at) {
        return new AgentSnapshot(null, SystemAgents.BOOKI_NAME, true, systemAgents.bookiContent(),
                String.join(",", wire(systemAgents.bookiFixedSkills())), at);
    }

    /** Freezes the agent and the user skills it lists (ADR-036); core skills are read live from the classpath. */
    private AgentSnapshot snapshotOf(Agent agent, Instant at) {
        List<String> keys = skillCatalog.userSkillKeys(agent.getContent()).stream().map(SkillKey::wire).toList();
        List<Skill> skills = keys.isEmpty() ? List.of()
                : userSkillRepository.findByUserIdAndKeyIn(agent.getUser().getId(), keys).stream()
                        .map(row -> SkillMarkdown.parseUser(row.skillKey(), row.getContent()))
                        .toList();
        return new AgentSnapshot(agent.getId(), agent.getName(), false, agent.getContent(), agent.getFixedSkills(),
                at, SnapshotSkills.write(skills));
    }

    // ------------------------------------------------------------------

    private User user(Long userId) {
        return userRepository.findById(userId).orElseThrow();
    }

    /** BooKI or someone else's agent → 403 (AccessDeniedException is mapped in GlobalExceptionHandler). */
    private Agent owned(Long userId, Long agentId, String deniedMessage) {
        if (SystemAgents.isBooki(agentId)) {
            throw new AccessDeniedException(deniedMessage);
        }
        return agentRepository.findByIdAndUserId(agentId, userId)
                .orElseThrow(() -> new AccessDeniedException(deniedMessage));
    }

    private static Agent newAgent(User user, String requestedName, String content) {
        AgentMarkdown.validate(content);
        AgentMarkdown.Meta meta = AgentMarkdown.parse(content);
        Agent agent = new Agent();
        agent.setUser(user);
        agent.setName(requestedName != null && !requestedName.isBlank()
                ? requestedName.trim()
                : truncate(meta.name().orElse(DEFAULT_NAME)));
        agent.setContent(content);
        agent.setFixedSkills(meta.fixedSkillsColumn());
        return agent;
    }

    private static String truncate(String name) {
        return name.length() <= 120 ? name : name.substring(0, 120);
    }

    /** The user's default agent id; BooKI's id when they never picked one. */
    private static Long defaultIdOf(User user) {
        return user.getDefaultAgent() != null ? user.getDefaultAgent().getId() : SystemAgents.BOOKI_ID;
    }

    private AgentSummaryResponse bookiSummary(Long defaultId) {
        return new AgentSummaryResponse(SystemAgents.BOOKI_ID, SystemAgents.BOOKI_NAME, true,
                defaultId == SystemAgents.BOOKI_ID, wire(systemAgents.bookiFixedSkills()), Instant.EPOCH);
    }

    /** Fixed skills that resolve — core or the owner's own; a misspelled key is not shown as a skill. */
    private AgentSummaryResponse summary(Agent a, Long defaultId, Set<String> mine) {
        List<String> fixed = AgentMarkdown.skillsFromColumn(a.getFixedSkills()).stream()
                .filter(k -> skillCatalog.isCore(k) || mine.contains(k.wire()))
                .map(SkillKey::wire).toList();
        return new AgentSummaryResponse(a.getId(), a.getName(), false, a.getId().equals(defaultId),
                fixed, a.getUpdatedAt());
    }

    private Set<String> userSkillKeys(Long userId) {
        return userSkillRepository.findByUserIdOrderByIdAsc(userId).stream()
                .map(UserSkill::getKey).collect(Collectors.toSet());
    }

    private AgentResponse full(Agent a, Long defaultId) {
        AgentSummaryResponse s = summary(a, defaultId, userSkillKeys(a.getUser().getId()));
        return new AgentResponse(s.id(), s.name(), false, s.isDefault(), s.fixedSkills(), s.updatedAt(), a.getContent());
    }

    private static List<String> wire(List<SkillKey> keys) {
        return keys.stream().map(SkillKey::wire).toList();
    }
}
