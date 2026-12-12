package com.booki.service.impl;

import com.booki.agent.AgentChatClients;
import com.booki.agent.QuizSkill;
import com.booki.ai.ActivityContent;
import com.booki.ai.ActivityContentService;
import com.booki.ai.PageRangeResolver;
import com.booki.domain.AgentSnapshot;
import com.booki.domain.PageMode;
import com.booki.domain.QuizAttempt;
import com.booki.domain.QuizRequest;
import com.booki.domain.Session;
import com.booki.dto.GenerateQuizRequest;
import com.booki.dto.QuizAnswerResponse;
import com.booki.dto.QuizAttemptResponse;
import com.booki.dto.QuizConfigResponse;
import com.booki.dto.QuizGenerateResponse;
import com.booki.dto.QuizQuestionResponse;
import com.booki.dto.QuizReportResponse;
import com.booki.dto.SubmitQuizAnswerRequest;
import com.booki.repository.QuizAttemptRepository;
import com.booki.repository.QuizRequestRepository;
import com.booki.repository.SessionRepository;
import com.booki.service.AgentService;
import com.booki.service.QuizService;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * The quiz panel: generation and grading are the agent's quiz skill
 * ({@link QuizSkill}, ADR-035) — written with the session agent's personality
 * and difficulty — and this service records what the panel needs (the request,
 * every scored attempt) for progress and the quiz report.
 */
@Service
@RequiredArgsConstructor
public class QuizServiceImpl implements QuizService {

    private final SessionRepository sessionRepository;
    private final ActivityContentService activityContentService;
    private final QuizAttemptRepository quizAttemptRepository;
    private final QuizRequestRepository quizRequestRepository;
    private final PageRangeResolver pageRangeResolver;
    private final AgentService agentService;
    private final AgentChatClients chatClients;
    private final QuizSkill quizSkill;

    /** Target size of each page sub-range generated in its own call — keeps coverage even across a wide request instead of relying on the model to "spread out" over one large one. */
    private static final int PAGES_PER_BLOCK = 5;

    @Override
    public QuizGenerateResponse generateQuiz(Long userId, Long sessionId, GenerateQuizRequest request) {
        Session session = findOwned(userId, sessionId);
        AgentSnapshot agent = agentService.effectiveSnapshot(session);
        String provider = chatClients.resolveName(session.getAiProvider());

        int questionCount = clamp(request.getQuestionCount() == null ? 3 : request.getQuestionCount(), 1, 20);
        PageRangeResolver.PhysicalRange range = pageRangeResolver.resolve(
                session.getDocument(), request.getStartPage(), request.getEndPage(), PageMode.ofWire(request.getPageMode()));
        int startPage = range.start();
        int endPage = range.end();

        List<QuizQuestionResponse> questions = new ArrayList<>(questionCount);
        for (PageBlock block : splitIntoBlocks(startPage, endPage, questionCount)) {
            ActivityContent content = activityContentService.resolve(
                    session.getDocument(), chatClients.readsPdf(provider), block.startPage(), block.endPage());
            questions.addAll(quizSkill.generate(session, agent, provider, content,
                    block.startPage(), block.endPage(), block.questionCount()));
        }
        for (int i = 0; i < questions.size(); i++) {
            questions.get(i).setId(i + 1);
        }

        QuizRequest quizRequest = new QuizRequest();
        quizRequest.setSession(session);
        quizRequest.setStartPage(startPage);
        quizRequest.setEndPage(endPage);
        quizRequest.setQuestionCount(questions.size());
        quizRequest.setPageMode(PageMode.ofWire(request.getPageMode()));
        quizRequestRepository.save(quizRequest);

        QuizConfigResponse config = new QuizConfigResponse(
                agent.getName(), questions.size(), startPage, endPage, quizRequest.getId());
        return new QuizGenerateResponse(questions, config);
    }

    private record PageBlock(int startPage, int endPage, int questionCount) {
    }

    /**
     * Splits {@code [startPage, endPage]} into contiguous sub-ranges of at most
     * {@link #PAGES_PER_BLOCK} pages each (never more blocks than questions, so
     * every block gets at least one), and spreads {@code questionCount} across
     * them as evenly as possible. Each block is later resolved and generated
     * from only its own pages — coverage is enforced by construction, not left
     * to a prompt instruction the model might ignore on a large range.
     */
    private List<PageBlock> splitIntoBlocks(int startPage, int endPage, int questionCount) {
        int totalPages = endPage - startPage + 1;
        int numBlocks = Math.max(1, Math.min(questionCount, (int) Math.ceil(totalPages / (double) PAGES_PER_BLOCK)));

        List<PageBlock> blocks = new ArrayList<>(numBlocks);
        int pagesPerBlock = totalPages / numBlocks;
        int extraPages = totalPages % numBlocks;
        int questionsPerBlock = questionCount / numBlocks;
        int extraQuestions = questionCount % numBlocks;

        int page = startPage;
        for (int i = 0; i < numBlocks; i++) {
            int size = pagesPerBlock + (i < extraPages ? 1 : 0);
            int blockEnd = page + size - 1;
            int blockQuestions = questionsPerBlock + (i < extraQuestions ? 1 : 0);
            blocks.add(new PageBlock(page, blockEnd, blockQuestions));
            page = blockEnd + 1;
        }
        return blocks;
    }

    @Override
    public QuizAnswerResponse submitAnswer(Long userId, Long sessionId, SubmitQuizAnswerRequest request) {
        Session session = findOwned(userId, sessionId);
        AgentSnapshot agent = agentService.effectiveSnapshot(session);
        String answer = request.getAnswer() == null ? "" : request.getAnswer();
        Integer pageNumber = request.getPageNumber();

        QuizSkill.Grade grade;
        if (pageNumber == null || pageNumber < 1 || pageNumber > session.getDocument().getPageCount()) {
            grade = new QuizSkill.Grade(false, 0, "Page not found in this session.");
        } else {
            String provider = chatClients.resolveName(session.getAiProvider());
            ActivityContent content = activityContentService.resolve(session.getDocument(),
                    chatClients.readsPdf(provider), pageNumber, pageNumber);
            grade = quizSkill.grade(session, agent, provider, content, request.getQuestion(), answer);
        }

        // The panel records the attempt — that's what progress and the report read.
        // (The chat grades the same way through the same skill, but doesn't record.)
        QuizAttempt attempt = new QuizAttempt();
        attempt.setSession(session);
        if (request.getQuizRequestId() != null) {
            quizRequestRepository.findByIdAndSessionId(request.getQuizRequestId(), session.getId())
                    .ifPresent(attempt::setQuizRequest);
        }
        attempt.setPageNumber(request.getPageNumber());
        attempt.setQuestion(request.getQuestion() == null ? "" : request.getQuestion());
        attempt.setAnswer(answer);
        attempt.setAgentName(agent.getName());
        attempt.setCorrect(grade.correct());
        attempt.setScore(grade.score());
        attempt.setFeedback(grade.feedback());
        quizAttemptRepository.save(attempt);

        return new QuizAnswerResponse(grade.correct(), round2(grade.score()), grade.feedback());
    }

    @Override
    public QuizReportResponse getReport(Long userId, Long sessionId) {
        Session session = findOwned(userId, sessionId);
        List<QuizAttempt> attempts = quizAttemptRepository.findBySessionIdOrderByCreatedAtAsc(session.getId());

        List<QuizAttemptResponse> responses = attempts.stream().map(a -> new QuizAttemptResponse(
                a.getId(), a.getPageNumber(), a.getQuestion(), a.getAnswer(), a.getCorrect(), round2(a.getScore()),
                a.getFeedback(), a.getAgentName(), a.getCreatedAt()
        )).toList();

        int total = responses.size();
        long correctCount = responses.stream().filter(QuizAttemptResponse::isCorrect).count();
        double avg = total == 0 ? 0 : responses.stream().mapToDouble(QuizAttemptResponse::getScore).average().orElse(0);

        QuizReportResponse.Summary summary = new QuizReportResponse.Summary(
                total, (int) correctCount, total - (int) correctCount, (int) Math.round(avg * 100));
        return new QuizReportResponse(responses, summary);
    }

    private Session findOwned(Long userId, Long sessionId) {
        return sessionRepository.findByIdAndUserId(sessionId, userId)
                .orElseThrow(() -> new NoSuchElementException("Session not found"));
    }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
