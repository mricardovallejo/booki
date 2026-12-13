package com.booki.agent;

import com.booki.ai.ActivityContent;
import com.booki.domain.AgentSnapshot;
import com.booki.domain.Session;
import com.booki.domain.SkillKey;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.ArrayList;
import java.util.List;

/**
 * The tools the agent can call during a turn (ADR-035). Spring AI reads the
 * {@link Tool} annotations, sends the model a JSON schema for each method, and
 * runs the method when the model asks for it — the model decides <em>when</em>,
 * this code decides <em>what happens</em>.
 *
 * <p>One instance per turn: it carries the turn's session, agent and pages (so
 * a tool grades against the same pages the reader is on) and remembers which
 * skill was used, so the turn can be recorded with it. Cheap to create.
 */
public class SkillTools {

    private final SkillCatalog catalog;
    private final QuizSkill quizSkill;
    private final Session session;
    private final AgentSnapshot agent;
    private final String provider;
    private final ActivityContent content;
    private final List<SkillKey> loaded = new ArrayList<>();

    public SkillTools(SkillCatalog catalog, QuizSkill quizSkill, Session session, AgentSnapshot agent,
                      String provider, ActivityContent content) {
        this.catalog = catalog;
        this.quizSkill = quizSkill;
        this.session = session;
        this.agent = agent;
        this.provider = provider;
        this.content = content;
    }

    /** Only {@link #loadSkill} — for tests that don't grade. */
    public SkillTools(SkillCatalog catalog) {
        this(catalog, null, null, null, null, null);
    }

    @Tool(name = "loadSkill", description = """
            Loads the instructions of one of your skills. Call it before using a skill that is \
            listed under "Other skills", then follow the instructions it returns.""")
    public String loadSkill(@ToolParam(description = "The skill key, for example: summary") String skill) {
        List<Skill> available = agent != null ? catalog.toolbox(agent) : catalog.all();
        return SkillKey.fromWire(skill)
                .flatMap(key -> available.stream().filter(s -> s.key().equals(key)).findFirst())
                .map(found -> {
                    loaded.add(found.key());
                    return found.instructions();
                })
                .orElse("Unknown skill \"" + skill + "\". Valid keys: "
                        + String.join(", ", available.stream().map(s -> s.key().wire()).toList()) + ".");
    }

    @Tool(name = "gradeQuizAnswer", description = """
            Grades the reader's answer to a quiz question you asked, against the active pages, exactly as \
            the quiz panel grades. Call it when the reader answers your quiz question, then give them the \
            feedback and the score in your own voice. Practice only: nothing is recorded.""")
    public String gradeQuizAnswer(@ToolParam(description = "The quiz question you asked") String question,
                                  @ToolParam(description = "The reader's answer, word for word") String answer) {
        if (quizSkill == null) {
            return "Grading is not available right now.";
        }
        QuizSkill.Grade grade = quizSkill.grade(session, agent, provider, content, question, answer);
        loaded.add(SkillKey.QUIZ);
        return "SCORE: %.2f (%s)%nFEEDBACK: %s".formatted(grade.score(),
                grade.correct() ? "correct" : "needs work", grade.feedback());
    }

    /** The first skill the agent loaded this turn, if any. */
    public SkillKey firstLoaded() {
        return loaded.isEmpty() ? null : loaded.get(0);
    }
}
