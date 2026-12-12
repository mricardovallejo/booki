package com.booki.conversation;

import com.booki.agent.AgentChatClients;
import com.booki.agent.AgentPromptBuilder;
import com.booki.agent.SkillCatalog;
import com.booki.agent.SkillTools;
import com.booki.ai.ActivityContent;
import com.booki.ai.ActivityContentService;
import com.booki.ai.PageRangeResolver;
import com.booki.config.OutboundHttp;
import com.booki.domain.AgentSnapshot;
import com.booki.domain.Message;
import com.booki.domain.Session;
import com.booki.domain.SkillKey;
import com.booki.repository.MessageRepository;
import com.booki.repository.SessionRepository;
import com.booki.service.AgentService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeType;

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

    private static final String UNAVAILABLE =
            "The reading assistant is temporarily unavailable. Please try again in a moment.";
    private static final MimeType PDF = MimeType.valueOf("application/pdf");

    private final SessionRepository sessionRepository;
    private final MessageRepository messageRepository;
    private final ActivityContentService activityContentService;
    private final PageRangeResolver pageRangeResolver;
    private final AgentChatClients chatClients;
    private final AgentPromptBuilder promptBuilder;
    private final AgentService agentService;
    private final SkillCatalog skillCatalog;
    private final int historyWindow;

    public ConversationEngine(SessionRepository sessionRepository,
                              MessageRepository messageRepository,
                              ActivityContentService activityContentService,
                              PageRangeResolver pageRangeResolver,
                              AgentChatClients chatClients,
                              AgentPromptBuilder promptBuilder,
                              AgentService agentService,
                              SkillCatalog skillCatalog,
                              @Value("${booki.conversation.history-window:20}") int historyWindow) {
        this.sessionRepository = sessionRepository;
        this.messageRepository = messageRepository;
        this.activityContentService = activityContentService;
        this.pageRangeResolver = pageRangeResolver;
        this.chatClients = chatClients;
        this.promptBuilder = promptBuilder;
        this.agentService = agentService;
        this.skillCatalog = skillCatalog;
        this.historyWindow = Math.max(1, historyWindow);
    }

    public ConversationResult converse(ConversationRequest request) {
        Session session = sessionRepository.findByIdAndUserId(request.sessionId(), request.userId())
                .orElseThrow(() -> new NoSuchElementException("Session not found"));
        SkillKey requestedSkill = parseSkill(request.skill());

        // History from BEFORE this turn, so the new message is sent once (as the
        // user message), not also echoed inside the history.
        List<org.springframework.ai.chat.messages.Message> history = recentHistory(session.getId());
        Message userMessage = persist(session, Message.Speaker.USER, request.inputType(), request.text(), requestedSkill);

        String provider = chatClients.resolveName(session.getAiProvider());
        ActivityContent content = resolveActivityContent(session, request, chatClients.readsPdf(provider));
        AgentSnapshot agent = agentService.effectiveSnapshot(session);
        AgentPromptBuilder.AgentPrompt texts = promptBuilder.build(session, agent, content, requestedSkill, request.text());

        List<org.springframework.ai.chat.messages.Message> messages = new ArrayList<>();
        messages.add(new SystemMessage(texts.system()));
        messages.addAll(history);
        messages.add(userTurn(texts.user(), content));

        SkillTools tools = new SkillTools(skillCatalog);
        long startedAt = System.currentTimeMillis();
        String answer;
        try {
            // A Prompt built from Message objects is sent as is. Passing the text
            // through .system(String)/.user(String) would run it through the template
            // engine, and a "{" in a PDF or an agent would break rendering.
            answer = chatClients.get(provider).prompt(new Prompt(messages)).tools(tools).call().content();
        } catch (RuntimeException e) {
            log.error("agent.call failed provider={} agent={} durationMs={} cause={}", provider, agent.getName(),
                    System.currentTimeMillis() - startedAt, OutboundHttp.describeFailure(e));
            // The user's turn stays in history; we simply don't fabricate a reply.
            throw new ConversationFailedException(UNAVAILABLE, e);
        }
        if (answer == null || answer.isBlank()) {
            throw new ConversationFailedException(UNAVAILABLE, new IllegalStateException("Empty reply from " + provider));
        }
        SkillKey usedSkill = requestedSkill != null ? requestedSkill : tools.firstLoaded();
        log.info("agent.call ok provider={} agent={} skill={} durationMs={}", provider, agent.getName(),
                usedSkill == null ? "-" : usedSkill.wire(), System.currentTimeMillis() - startedAt);

        Message botMessage = persist(session, Message.Speaker.BOOKI, Message.InputType.TEXT, answer, usedSkill);
        return new ConversationResult(userMessage, botMessage);
    }

    private static SkillKey parseSkill(String skill) {
        if (skill == null || skill.isBlank()) {
            return null;
        }
        return SkillKey.fromWire(skill).orElseThrow(() -> new IllegalArgumentException("Unknown skill: " + skill));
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

    private static UserMessage userTurn(String text, ActivityContent content) {
        UserMessage.Builder builder = UserMessage.builder().text(text);
        if (content instanceof ActivityContent.DocumentReference doc) {
            builder.media(new Media(PDF, new ByteArrayResource(doc.pdfBytes())));
        }
        return builder.build();
    }

    /** Most recent {@code historyWindow} messages, in chronological order, as Spring AI messages. */
    private List<org.springframework.ai.chat.messages.Message> recentHistory(Long sessionId) {
        List<Message> newestFirst = messageRepository.findBySessionIdOrderByCreatedAtDesc(
                sessionId, PageRequest.of(0, historyWindow));
        List<Message> chronological = new ArrayList<>(newestFirst);
        Collections.reverse(chronological);
        return chronological.stream()
                .<org.springframework.ai.chat.messages.Message>map(m -> m.getSpeaker() == Message.Speaker.USER
                        ? new UserMessage(m.getMessage())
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
