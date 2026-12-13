package com.booki.conversation;

import com.booki.agent.AgentCall;
import com.booki.agent.AgentChatClients;
import com.booki.agent.AgentPromptBuilder;
import com.booki.agent.SkillCatalog;
import com.booki.agent.QuizSkill;
import com.booki.agent.SkillTools;
import com.booki.ai.ActivityContent;
import com.booki.ai.ActivityContentService;
import com.booki.ai.PageRangeResolver;
import com.booki.domain.AgentSnapshot;
import com.booki.domain.Message;
import com.booki.domain.Session;
import com.booki.domain.SkillKey;
import com.booki.repository.MessageRepository;
import com.booki.repository.SessionRepository;
import com.booki.service.AgentService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * Every conversational turn — text, quick action, slash command, transcribed
 * voice — runs here, as the session's agent (ADR-035):
 * <ol>
 *   <li>resolve and ownership-check the {@link Session} and its agent snapshot;</li>
 *   <li>read the recent history (before this turn) and persist the user turn;</li>
 *   <li>resolve the activity range into a PDF slice or extracted text;</li>
 *   <li>call the provider's Spring AI {@code ChatClient} with the system prompt
 *       (base rules → agent → skills → session → pages), the history, the user
 *       message, and the {@link SkillTools};</li>
 *   <li>persist BooKI's reply with the skill it ran, or raise a controlled failure.</li>
 * </ol>
 * It knows nothing about the transport: callers pass a {@link ConversationRequest}.
 */
@Slf4j
@Service
public class ConversationEngine {


    private final SessionRepository sessionRepository;
    private final MessageRepository messageRepository;
    private final ActivityContentService activityContentService;
    private final PageRangeResolver pageRangeResolver;
    private final AgentChatClients chatClients;
    private final AgentCall agentCall;
    private final AgentPromptBuilder promptBuilder;
    private final AgentService agentService;
    private final SkillCatalog skillCatalog;
    private final QuizSkill quizSkill;
    private final int historyWindow;

    public ConversationEngine(SessionRepository sessionRepository,
                              MessageRepository messageRepository,
                              ActivityContentService activityContentService,
                              PageRangeResolver pageRangeResolver,
                              AgentChatClients chatClients,
                              AgentCall agentCall,
                              AgentPromptBuilder promptBuilder,
                              AgentService agentService,
                              SkillCatalog skillCatalog,
                              QuizSkill quizSkill,
                              @Value("${booki.conversation.history-window:20}") int historyWindow) {
        this.sessionRepository = sessionRepository;
        this.messageRepository = messageRepository;
        this.activityContentService = activityContentService;
        this.pageRangeResolver = pageRangeResolver;
        this.chatClients = chatClients;
        this.agentCall = agentCall;
        this.promptBuilder = promptBuilder;
        this.agentService = agentService;
        this.skillCatalog = skillCatalog;
        this.quizSkill = quizSkill;
        this.historyWindow = Math.max(1, historyWindow);
    }

    public ConversationResult converse(ConversationRequest request) {
        Session session = sessionRepository.findByIdAndUserId(request.sessionId(), request.userId())
                .orElseThrow(() -> new NoSuchElementException("Session not found"));
        SkillKey requestedSkill = parseSkill(request.skill(), agentService.effectiveSnapshot(session));

        // History from BEFORE this turn, so the new message is sent once (as the
        // user message), not also echoed inside the history.
        List<org.springframework.ai.chat.messages.Message> history = recentHistory(session);
        Message userMessage = persist(session, Message.Speaker.USER, request.inputType(), request.text(), requestedSkill);

        String provider = chatClients.resolveName(session.getAiProvider());
        ActivityContent content = resolveActivityContent(session, request, chatClients.readsPdf(provider));
        AgentSnapshot agent = agentService.effectiveSnapshot(session);
        AgentPromptBuilder.AgentPrompt texts = promptBuilder.build(session, agent, content, requestedSkill, request.text());

        SkillTools tools = new SkillTools(skillCatalog, quizSkill, session, agent, provider, content);
        String answer = agentCall.call("chat", provider, session.getId(), agent.getName(), texts.system(),
                history, texts.user(), content, tools);
        SkillKey usedSkill = requestedSkill != null ? requestedSkill : tools.firstLoaded();
        log.info("chat.turn sessionId={} skill={}", session.getId(), usedSkill == null ? "-" : usedSkill.wire());

        Message botMessage = persist(session, Message.Speaker.BOOKI, Message.InputType.TEXT, answer, usedSkill);
        return new ConversationResult(userMessage, botMessage);
    }

    /** The requested skill must be one the session's agent can use (ADR-036). */
    private SkillKey parseSkill(String skill, AgentSnapshot agent) {
        if (skill == null || skill.isBlank()) {
            return null;
        }
        return SkillKey.fromWire(skill)
                .filter(key -> skillCatalog.toolbox(agent).stream().anyMatch(s -> s.key().equals(key)))
                .orElseThrow(() -> new IllegalArgumentException("Unknown skill: " + skill));
    }

    /**
     * The shared activity range (ADR-026) is required on every turn: a PDF slice
     * for providers that read PDFs, extracted text for the others (ADR-025/028).
     */
    private ActivityContent resolveActivityContent(Session session, ConversationRequest request, boolean readsPdf) {
        PageRangeResolver.PhysicalRange range = pageRangeResolver.resolve(
                session.getDocument(), request.pageStart(), request.pageEnd(), request.pageMode());
        return activityContentService.resolve(session.getDocument(), readsPdf, range.start(), range.end());
    }

    /**
     * Most recent {@code historyWindow} messages, in chronological order, as Spring AI messages.
     * Reader turns are rebuilt as they were sent (skill instructions + language reminder), not
     * as stored: the previous turn's user message carries Claude's cache breakpoint, so it has
     * to come back identical for the pages and history to be read from cache.
     */
    private List<org.springframework.ai.chat.messages.Message> recentHistory(Session session) {
        List<Message> newestFirst = messageRepository.findBySessionIdOrderByCreatedAtDesc(
                session.getId(), PageRequest.of(0, historyWindow));
        List<Message> chronological = new ArrayList<>(newestFirst);
        Collections.reverse(chronological);
        return chronological.stream()
                .<org.springframework.ai.chat.messages.Message>map(m -> m.getSpeaker() == Message.Speaker.USER
                        ? new UserMessage(promptBuilder.user(session, m.getSkill(), m.getMessage()))
                        : new AssistantMessage(m.getMessage()))
                .toList();
    }

    private Message persist(Session session, Message.Speaker speaker, Message.InputType inputType, String text,
                            SkillKey skill) {
        Message message = new Message();
        message.setSession(session);
        message.setSpeaker(speaker);
        message.setInputType(inputType);
        message.setMessage(text);
        message.setSkill(skill);
        return messageRepository.save(message);
    }
}
