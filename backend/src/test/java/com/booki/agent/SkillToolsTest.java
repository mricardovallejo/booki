package com.booki.agent;

import com.booki.ai.ActivityContent;
import com.booki.domain.AgentSnapshot;
import com.booki.domain.Session;
import com.booki.domain.SkillKey;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The chat's gradeQuizAnswer goes through the very same QuizSkill.grade as the
 * quiz panel. It records nothing by construction: SkillTools has no repository.
 */
class SkillToolsTest {

    @Test
    void chatGradingUsesTheQuizSkillAndMarksTheTurnAsQuiz() {
        QuizSkill quizSkill = mock(QuizSkill.class);
        Session session = new Session();
        AgentSnapshot agent = new AgentSnapshot(null, "BooKI", true, "x", "explain", Instant.EPOCH);
        ActivityContent pages = new ActivityContent.PlainText("Bees build hexagons.");
        when(quizSkill.grade(eq(session), eq(agent), eq("claude"), eq(pages), eq("Why hexagons?"), any()))
                .thenReturn(new QuizSkill.Grade(true, 0.7, "Right: least wax. You missed the honey storage."));

        SkillTools tools = new SkillTools(new SkillCatalog(), quizSkill, session, agent, "claude", pages);
        String result = tools.gradeQuizAnswer("Why hexagons?", "They fit more");

        assertThat(result).contains("SCORE: 0.70 (correct)", "FEEDBACK: Right: least wax.");
        assertThat(tools.firstLoaded()).isEqualTo(SkillKey.QUIZ);
    }

    @Test
    void passMarkIsDecidedInCodeNotByTheModel() {
        assertThat(QuizSkill.parseGrade("SCORE: 0.59\nFEEDBACK: close").correct()).isFalse();
        assertThat(QuizSkill.parseGrade("SCORE: 0.6\nFEEDBACK: ok").correct()).isTrue();
        assertThat(QuizSkill.parseGrade("no format at all").score()).isZero();
    }
}
