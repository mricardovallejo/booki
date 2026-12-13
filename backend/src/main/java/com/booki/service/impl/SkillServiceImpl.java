package com.booki.service.impl;

import com.booki.agent.Skill;
import com.booki.agent.SkillCatalog;
import com.booki.agent.SkillMarkdown;
import com.booki.domain.SkillKey;
import com.booki.domain.User;
import com.booki.domain.UserSkill;
import com.booki.dto.SkillResponse;
import com.booki.dto.SkillTemplateResponse;
import com.booki.dto.UserSkillRequest;
import com.booki.dto.UserSkillResponse;
import com.booki.repository.UserRepository;
import com.booki.repository.UserSkillRepository;
import com.booki.service.SkillService;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;

@Service
public class SkillServiceImpl implements SkillService {

    private final SkillCatalog skillCatalog;
    private final UserSkillRepository userSkillRepository;
    private final UserRepository userRepository;
    private final String template;

    public SkillServiceImpl(SkillCatalog skillCatalog, UserSkillRepository userSkillRepository,
                            UserRepository userRepository) {
        this.skillCatalog = skillCatalog;
        this.userSkillRepository = userSkillRepository;
        this.userRepository = userRepository;
        try {
            this.template = new ClassPathResource("agents/skill-template.md").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Missing classpath resource agents/skill-template.md", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<SkillResponse> list(Long userId) {
        List<SkillResponse> result = new ArrayList<>(skillCatalog.all().stream().map(SkillResponse::of).toList());
        for (UserSkill row : userSkillRepository.findByUserIdOrderByIdAsc(userId)) {
            result.add(SkillResponse.of(parse(row), row.getId()));
        }
        return result;
    }

    @Override
    public SkillTemplateResponse template() {
        return new SkillTemplateResponse(template, SkillMarkdown.MAX_CHARS);
    }

    @Override
    @Transactional(readOnly = true)
    public UserSkillResponse get(Long userId, Long id) {
        return full(owned(userId, id));
    }

    @Override
    @Transactional
    public UserSkillResponse create(Long userId, UserSkillRequest request) {
        User user = userRepository.findById(userId).orElseThrow();
        String content = request.getContent() != null ? request.getContent() : template;
        boolean explicit = request.getKey() != null && !request.getKey().isBlank();
        String rawKey = explicit
                ? request.getKey()
                : freeKey(userId, slug(SkillMarkdown.parseUser(SkillKey.DISCUSSION, content).name()));
        SkillKey key = SkillKey.fromWire(rawKey)
                .orElseThrow(() -> new IllegalArgumentException(
                        "key: lowercase letters, digits and underscores, starting with a letter"));
        if (skillCatalog.isCore(key)) {
            throw new IllegalArgumentException("key: \"" + key + "\" is a built-in skill");
        }
        if (userSkillRepository.existsByUserIdAndKey(userId, key.wire())) {
            throw new IllegalArgumentException("key: you already have a skill \"" + key + "\"");
        }
        Skill parsed = SkillMarkdown.parseUser(key, content);
        UserSkill row = new UserSkill();
        row.setUser(user);
        row.setKey(key.wire());
        row.setName(truncate(parsed.name()));
        row.setContent(content);
        return full(userSkillRepository.saveAndFlush(row));
    }

    @Override
    @Transactional
    public UserSkillResponse update(Long userId, Long id, UserSkillRequest request) {
        UserSkill row = owned(userId, id);
        if (request.getContent() != null) {
            Skill parsed = SkillMarkdown.parseUser(row.skillKey(), request.getContent());
            row.setContent(request.getContent());
            row.setName(truncate(parsed.name()));
        }
        return full(userSkillRepository.saveAndFlush(row));
    }

    @Override
    @Transactional
    public void delete(Long userId, Long id) {
        // Agents that list it simply stop seeing it; running sessions keep their snapshot.
        userSkillRepository.delete(owned(userId, id));
    }

    // ------------------------------------------------------------------

    private UserSkill owned(Long userId, Long id) {
        return userSkillRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new AccessDeniedException("Only your own skills can be read or changed."));
    }

    private static Skill parse(UserSkill row) {
        return SkillMarkdown.parseUser(row.skillKey(), row.getContent());
    }

    private static UserSkillResponse full(UserSkill row) {
        Skill s = parse(row);
        return new UserSkillResponse(row.getId(), row.getKey(), row.getName(), s.command(), s.description(),
                row.getUpdatedAt(), row.getContent());
    }

    /** A derived key that is not taken: "my_skill", then "my_skill_2", "my_skill_3"… */
    private String freeKey(Long userId, String base) {
        String candidate = base;
        for (int n = 2; skillCatalog.isCore(new SkillKey(candidate))
                || userSkillRepository.existsByUserIdAndKey(userId, candidate); n++) {
            String suffix = "_" + n;
            candidate = (base.length() + suffix.length() <= SkillKey.MAX_LENGTH
                    ? base : base.substring(0, SkillKey.MAX_LENGTH - suffix.length())) + suffix;
        }
        return candidate;
    }

    /** "Análisis de caso!" → "analisis_de_caso". */
    static String slug(String name) {
        String ascii = Normalizer.normalize(name == null ? "" : name, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        String slug = ascii.toLowerCase().replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
        if (slug.isEmpty() || !Character.isLetter(slug.charAt(0))) {
            slug = "skill_" + slug;
        }
        return slug.length() <= SkillKey.MAX_LENGTH ? slug : slug.substring(0, SkillKey.MAX_LENGTH).replaceAll("_+$", "");
    }

    private static String truncate(String name) {
        return name.length() <= 120 ? name : name.substring(0, 120);
    }
}
