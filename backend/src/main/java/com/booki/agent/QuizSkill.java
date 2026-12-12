package com.booki.agent;

import com.booki.ai.ActivityContent;
import com.booki.domain.AgentSnapshot;
import com.booki.domain.Session;
import com.booki.domain.SkillKey;
import com.booki.dto.QuizQuestionResponse;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The quiz skill (ADR-035) — the one way BooKI writes and grades quiz
 * questions, used by the quiz panel (which records the attempts) and by the
 * chat (practice: graded the same way, not recorded).
 *
 * <p>Questions and grading are written by the session's agent — its
 * personality and its "Difficulty" section decide the kind of question and how
 * strict to be. What must hold is decided here, in code: the reply formats are
 * parsed, and an answer is correct when it scores at least {@link #PASS_SCORE}
 * (ADR-023), whatever the model says.
 */
@Component
public class QuizSkill {

    /**
     * A single scale drives the whole quiz report: {@code correct} is just
     * "scored at least this", so the correction summary's correct-count and its
     * average score never tell contradictory stories.
     */
    public static final double PASS_SCORE = 0.6;

    private static final Pattern SCORE_PATTERN = Pattern.compile("SCORE:\\s*([0-9]*\\.?[0-9]+)");
    private static final Pattern FEEDBACK_PATTERN = Pattern.compile("FEEDBACK:\\s*(.+)", Pattern.DOTALL);
    /** One question block per PAGE/QUESTION pair in the model's reply. */
    private static final Pattern QUESTION_BLOCK_PATTERN = Pattern.compile(
            "PAGE:\\s*(\\d+)\\s*\\n\\s*QUESTION:\\s*(.+?)(?=\\n\\s*PAGE:\\s*\\d+|$)", Pattern.DOTALL);

    private final AgentCall agentCall;
    private final AgentPromptBuilder promptBuilder;
    private final SkillCatalog skillCatalog;

    public QuizSkill(AgentCall agentCall, AgentPromptBuilder promptBuilder, SkillCatalog skillCatalog) {
        this.agentCall = agentCall;
        this.promptBuilder = promptBuilder;
        this.skillCatalog = skillCatalog;
    }

    public record Grade(boolean correct, double score, String feedback) {
    }

    /** {@code count} questions spread over {@code startPage..endPage} — whose content is {@code content}. */
    public List<QuizQuestionResponse> generate(Session session, AgentSnapshot agent, String provider,
                                               ActivityContent content, int startPage, int endPage, int count) {
        String system = promptBuilder.taskSystem(session, agent, content, "Quiz questions",
                skillCatalog.get(SkillKey.QUIZ).instructions());
        String instruction = "Write exactly " + count + " quiz questions covering pages "
                + startPage + " to " + endPage + ", spread across that range — not clustered "
                + "on one page. Do not ask about any page or information outside that range. "
                + "Respond with exactly " + count + " blocks in this exact format, one per question:\n"
                + "PAGE: <page number>\nQUESTION: <the question>\n\n" + AgentPromptBuilder.languageReminder(session);
        String reply = agentCall.call("quiz.generate", provider, session.getId(), agent.getName(), system,
                List.of(), instruction, content, null);
        return parseQuestions(reply, count, startPage, endPage);
    }

    /** Grades one answer against {@code content} (the question's page). */
    public Grade grade(Session session, AgentSnapshot agent, String provider, ActivityContent content,
                       String question, String answer) {
        String system = promptBuilder.taskSystem(session, agent, content, "Grade a quiz answer",
                skillCatalog.quizGrading());
        String instruction = "Question: " + (question == null ? "" : question) + "\n"
                + "Reader's answer: " + (answer == null || answer.isBlank() ? "(no answer given)" : answer)
                + "\n\nGrade the answer now, in the required format.\n\n" + AgentPromptBuilder.languageReminder(session);
        String reply = agentCall.call("quiz.grade", provider, session.getId(), agent.getName(), system,
                List.of(), instruction, content, null);
        return parseGrade(reply);
    }

    /** Parses PAGE/QUESTION blocks; falls back to one whole-reply question if the format wasn't followed. */
    static List<QuizQuestionResponse> parseQuestions(String reply, int count, int startPage, int endPage) {
        List<QuizQuestionResponse> questions = new ArrayList<>(count);
        Matcher matcher = QUESTION_BLOCK_PATTERN.matcher(reply);
        int i = 0;
        while (matcher.find() && i < count) {
            int pageNumber = Math.max(startPage, Math.min(endPage, Integer.parseInt(matcher.group(1))));
            questions.add(new QuizQuestionResponse(++i, pageNumber, matcher.group(2).strip()));
        }
        if (questions.isEmpty()) {
            questions.add(new QuizQuestionResponse(1, startPage, reply.strip()));
        }
        return questions;
    }

    /** SCORE/FEEDBACK → a grade; degrades to score 0 with the raw text as feedback if the format wasn't followed. */
    static Grade parseGrade(String reply) {
        Matcher scoreMatcher = SCORE_PATTERN.matcher(reply);
        Matcher feedbackMatcher = FEEDBACK_PATTERN.matcher(reply);
        double score;
        try {
            score = scoreMatcher.find() ? Math.max(0, Math.min(1, Double.parseDouble(scoreMatcher.group(1)))) : 0.0;
        } catch (NumberFormatException e) {
            score = 0.0;
        }
        String feedback = feedbackMatcher.find() ? feedbackMatcher.group(1).strip() : reply.strip();
        return new Grade(score >= PASS_SCORE, score, feedback);
    }
}
