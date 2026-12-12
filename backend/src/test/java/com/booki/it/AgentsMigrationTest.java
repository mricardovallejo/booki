package com.booki.it;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V2__agents.sql then V3__drop_profiles.sql on real rows (H2, PostgreSQL mode): edited tutor profiles
 * become agents, untouched copies don't, defaults and sessions are rewired.
 */
class AgentsMigrationTest {

    @Test
    void editedProfilesBecomeAgentsAndSessionsGetASnapshot() throws Exception {
        String url = "jdbc:h2:mem:agents_" + UUID.randomUUID().toString().replace("-", "")
                + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        Flyway.configure().dataSource(url, "sa", "").locations("classpath:db/migration")
                .target("1").load().migrate();

        try (Connection c = DriverManager.getConnection(url, "sa", ""); Statement s = c.createStatement()) {
            s.execute("INSERT INTO users (email, password_hash, name) VALUES ('a@x', 'h', 'Ana'), ('b@x', 'h', 'Bob')");
            s.execute("INSERT INTO reader_profiles (user_id, name, context) VALUES (1, 'Kid', '12 years old')");
            s.execute("UPDATE users SET default_reader_profile_id = (SELECT id FROM reader_profiles WHERE name = 'Kid') WHERE id = 1");
            s.execute("""
                    INSERT INTO ai_profiles (user_id, name, based_on_template, is_default, persona_text, persona_original_text) VALUES
                      (1, 'BooKI', 'booki', TRUE, 'Edited persona', 'orig'),
                      (1, 'Teacher', 'teacher', FALSE, 'same', 'same'),
                      (2, 'Critic', 'critic', TRUE, 'Sharper', 'orig')""");
            s.execute("INSERT INTO documents (user_id, title, file_path, page_count) VALUES (1, 'd', 'f', 3)");
            s.execute("""
                    INSERT INTO sessions (user_id, document_id, start_page, end_page, current_page, ai_profile_id, difficulty) VALUES
                      (1, 1, 1, 1, 1, 1, 'easy'), (1, 1, 1, 1, 1, 2, 'easy')""");
        }

        Flyway.configure().dataSource(url, "sa", "").locations("classpath:db/migration")
                .target("2").load().migrate();

        try (Connection c = DriverManager.getConnection(url, "sa", ""); Statement s = c.createStatement()) {
            ResultSet agents = s.executeQuery("SELECT user_id, name, fixed_skills, content FROM agents ORDER BY id");
            assertThat(agents.next()).isTrue();
            assertThat(agents.getString("name")).isEqualTo("BooKI (mine)");
            assertThat(agents.getString("fixed_skills")).isEqualTo("explain");
            assertThat(agents.getString("content"))
                    .contains("name: BooKI (mine)", "## Personality\nEdited persona", "## Who reads\n12 years old");
            assertThat(agents.next()).isTrue();
            assertThat(agents.getString("name")).isEqualTo("Critic");
            assertThat(agents.getString("content")).doesNotContain("Who reads");
            assertThat(agents.next()).as("untouched Teacher is not migrated").isFalse();

            ResultSet users = s.executeQuery("SELECT COUNT(*) FROM users WHERE default_agent_id IS NOT NULL");
            users.next();
            assertThat(users.getInt(1)).isEqualTo(2);

            ResultSet sessions = s.executeQuery(
                    "SELECT agent_id, agent_name, agent_system, agent_snapshot_at FROM sessions ORDER BY id");
            sessions.next();
            assertThat(sessions.getString("agent_name")).isEqualTo("BooKI (mine)");
            assertThat(sessions.getBoolean("agent_system")).isFalse();
            assertThat(sessions.getTimestamp("agent_snapshot_at")).isNotNull();
            sessions.next();
            assertThat(sessions.getObject("agent_id")).isNull();
            assertThat(sessions.getString("agent_name")).isEqualTo("BooKI");
            assertThat(sessions.getBoolean("agent_system")).isTrue();
        }

        // V3: the old model goes, the agents and snapshots stay.
        Flyway.configure().dataSource(url, "sa", "").locations("classpath:db/migration").load().migrate();

        try (Connection c = DriverManager.getConnection(url, "sa", ""); Statement s = c.createStatement()) {
            ResultSet tables = s.executeQuery("""
                    SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES
                    WHERE LOWER(TABLE_NAME) IN ('ai_profiles', 'reader_profiles', 'app_profile_slots')""");
            tables.next();
            assertThat(tables.getInt(1)).isZero();

            ResultSet columns = s.executeQuery("""
                    SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
                    WHERE LOWER(COLUMN_NAME) IN ('difficulty', 'ai_profile_id', 'reader_profile_id',
                                                 'default_reader_profile_id', 'enabled_capabilities',
                                                 'legacy_ai_profile_id')""");
            columns.next();
            assertThat(columns.getInt(1)).isZero();

            ResultSet agents = s.executeQuery("SELECT COUNT(*) FROM agents");
            agents.next();
            assertThat(agents.getInt(1)).isEqualTo(2);

            ResultSet snapshots = s.executeQuery("SELECT agent_name FROM sessions ORDER BY id");
            snapshots.next();
            assertThat(snapshots.getString(1)).isEqualTo("BooKI (mine)");
            snapshots.next();
            assertThat(snapshots.getString(1)).isEqualTo("BooKI");

            ResultSet defaults = s.executeQuery("SELECT COUNT(*) FROM users WHERE default_agent_id IS NOT NULL");
            defaults.next();
            assertThat(defaults.getInt(1)).isEqualTo(2);
        }
    }
}
