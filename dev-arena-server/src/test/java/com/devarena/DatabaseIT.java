package com.devarena;

import java.util.UUID;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.devarena.conversation.entity.ChatMessage;
import com.devarena.conversation.entity.Conversation;
import com.devarena.conversation.mapper.ChatMessageMapper;
import com.devarena.conversation.mapper.ConversationMapper;
import com.devarena.project.entity.Project;
import com.devarena.project.mapper.ProjectMapper;
import com.devarena.requirement.entity.Requirement;
import com.devarena.requirement.entity.RequirementChange;
import com.devarena.requirement.mapper.RequirementChangeMapper;
import com.devarena.requirement.mapper.RequirementMapper;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 只在 Maven 的 mysql-it 验证阶段运行，容器与开发库完全独立。 */
@Testcontainers
@ActiveProfiles({"demo", "mysql"})
@SpringBootTest(properties = {"devarena.scenarios.path=", "devarena.scenarios.default-id=study-room"})
class DatabaseIT {

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
            .withDatabaseName("devarena")
            .withUsername("devarena_app")
            .withPassword(UUID.randomUUID().toString());

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("DEVARENA_DB_HOST", MYSQL::getHost);
        registry.add("DEVARENA_DB_PORT", MYSQL::getFirstMappedPort);
        registry.add("DEVARENA_DB_PASSWORD", MYSQL::getPassword);
    }

    @Autowired
    Flyway flyway;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    ProjectMapper projects;

    @Autowired
    ConversationMapper conversations;

    @Autowired
    ChatMessageMapper messages;

    @Autowired
    RequirementMapper requirements;

    @Autowired
    RequirementChangeMapper changes;

    @Test
    void migratesAnEmptyDatabaseAndCanRunAgain() {
        assertThat(jdbc.getDataSource()).isInstanceOfSatisfying(HikariDataSource.class, pool ->
                assertThat(pool.getJdbcUrl()).contains(":" + MYSQL.getFirstMappedPort() + "/devarena?"));
        String cipher = jdbc.queryForObject("SHOW SESSION STATUS LIKE 'Ssl_cipher'", (rs, row) -> rs.getString("Value"));
        assertThat(cipher).isNotBlank();
        assertThat(jdbc.queryForObject("SELECT TIMESTAMPDIFF(SECOND, UTC_TIMESTAMP(), NOW())", Long.class)).isZero();
        assertThat(jdbc.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema = DATABASE()",
                String.class)).contains("project", "conversation", "message", "requirement", "requirement_change",
                "flyway_schema_history");
        assertThat(jdbc.queryForObject("SELECT @@character_set_database", String.class)).isEqualTo("utf8mb4");
        assertThat(jdbc.queryForObject("SELECT CURRENT_USER()", String.class)).startsWith("devarena_app@");
        flyway.validate();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
    }

    @Test
    @Transactional
    void mapsTheWholeProjectIncludingOrderedMessagesAndRequirementHistory() {
        Project project = project();
        assertThat(project.getId()).isPositive();
        var savedProject = projects.selectById(project.getId());
        assertThat(savedProject.getScenarioId()).isEqualTo("study-room");
        assertThat(savedProject.getScenarioRevision()).isEqualTo(2);
        assertThat(savedProject.getStatus()).isEqualTo(Project.Status.ACTIVE);
        assertThat(savedProject.getCreatedAt()).isNotNull();
        assertThat(savedProject.getUpdatedAt()).isNotNull();

        Conversation chat = conversation(project, "interview");
        var answer = message(project, chat, 2L, ChatMessage.Role.ASSISTANT, "同一个座位不能重复预约。📚");
        message(project, chat, 1L, ChatMessage.Role.USER, "最担心什么？");
        assertThat(conversations.selectById(chat.getId()).getSessionId()).isEqualTo("interview");
        var history = messages.selectList(Wrappers.lambdaQuery(ChatMessage.class)
                .eq(ChatMessage::getConversationId, chat.getId()).orderByAsc(ChatMessage::getSequenceNo));
        assertThat(history).extracting(ChatMessage::getRole)
                .containsExactly(ChatMessage.Role.USER, ChatMessage.Role.ASSISTANT);
        assertThat(history.getLast().getContent()).isEqualTo(answer.getContent());

        var requirement = requirements.selectById(requirement(project, answer).getId());
        assertThat(requirement.getSourceMessageId()).isEqualTo(answer.getId());
        assertThat(requirement.getStatus()).isEqualTo(Requirement.Status.DRAFT);
        assertThat(requirement.getVersion()).isOne();
        var original = change(requirement, RequirementChange.ChangeType.CREATED);
        requirement.setVersion(2);
        requirement.setStatus(Requirement.Status.CONFIRMED);
        assertThat(requirements.updateById(requirement)).isOne();
        var confirmed = change(requirement, RequirementChange.ChangeType.CONFIRMED);
        assertThat(requirements.selectById(requirement.getId()).getVersion()).isEqualTo(2);
        assertThat(changes.selectById(original.getId()).getSnapshot()).contains("DRAFT");
        assertThat(changes.selectById(confirmed.getId()).getChangeType()).isEqualTo(RequirementChange.ChangeType.CONFIRMED);
        assertThat(changes.selectById(confirmed.getId()).getSnapshot()).contains("CONFIRMED");
    }

    @Test
    @Transactional
    void rejectsDuplicateSessionsSequencesAndVersions() {
        Project project = project();
        Conversation chat = conversation(project, "Visit");
        conversation(project, "visit");
        assertThatThrownBy(() -> conversation(project, "Visit")).isInstanceOf(DuplicateKeyException.class);
        var reply = message(project, chat, 1L, ChatMessage.Role.ASSISTANT, "需要预约。");
        assertThatThrownBy(() -> message(project, chat, 1L, ChatMessage.Role.USER, "重复序号"))
                .isInstanceOf(DuplicateKeyException.class);
        var draft = requirements.selectById(requirement(project, reply).getId());
        change(draft, RequirementChange.ChangeType.CREATED);
        assertThatThrownBy(() -> change(draft, RequirementChange.ChangeType.UPDATED))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    @Transactional
    void cannotLinkAMessageOrRequirementToAnotherProject() {
        var first = project();
        var second = project();
        var chat = conversation(first, "project-one");
        var reply = message(first, chat, 1L, ChatMessage.Role.ASSISTANT, "早上八点开门。");
        assertThatThrownBy(() -> message(second, chat, 2L, ChatMessage.Role.USER, "跨项目"))
                .isInstanceOf(DataIntegrityViolationException.class).hasStackTraceContaining("fk_message_conversation");
        assertThatThrownBy(() -> requirement(second, reply))
                .isInstanceOf(DataIntegrityViolationException.class).hasStackTraceContaining("fk_requirement_source");
        assertThatThrownBy(() -> projects.deleteById(first.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @Transactional
    void rejectsInvalidValuesEvenWhenWrittenOutsideJava() {
        assertThatThrownBy(() -> jdbc.update("""
                        INSERT INTO project (name, scenario_id, scenario_revision) VALUES ('无效版本','study-room',0)
                        """))
                .isInstanceOf(DataAccessException.class).hasStackTraceContaining("chk_project_scenario");
        var project = project();
        var chat = conversation(project, "bad-order");
        assertThatThrownBy(() -> message(project, chat, 0L, ChatMessage.Role.USER, "无效序号"))
                .isInstanceOf(DataAccessException.class).hasStackTraceContaining("chk_message_sequence");
        var manual = new Requirement();
        manual.setProjectId(project.getId());
        manual.setTitle("手工录入");
        manual.setDescription("可以没有来源消息");
        requirements.insert(manual);
        assertThatThrownBy(() -> jdbc.update("""
                        INSERT INTO requirement_change (requirement_id, version, change_type, snapshot)
                        VALUES (?, 1, 'CREATED', '[]')
                        """, manual.getId()))
                .isInstanceOf(DataAccessException.class).hasStackTraceContaining("chk_requirement_change_snapshot");
    }

    @Test
    void rollsBackTheEntireTransactionOnAConstraintFailure() {
        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> {
            Project project = project();
            conversation(project, "duplicate");
            conversation(project, "duplicate");
        })).isInstanceOf(DuplicateKeyException.class);
        assertThat(projects.selectCount(null)).isZero();
        assertThat(conversations.selectCount(null)).isZero();
    }

    private Project project() {
        var project = new Project();
        project.setName("需求采访练习");
        project.setScenarioId("study-room");
        project.setScenarioRevision(2);
        projects.insert(project);
        return project;
    }

    private Conversation conversation(Project project, String sessionId) {
        var chat = new Conversation();
        chat.setProjectId(project.getId());
        chat.setSessionId(sessionId);
        conversations.insert(chat);
        return chat;
    }

    private ChatMessage message(Project project, Conversation chat, long sequence, ChatMessage.Role role, String content) {
        var message = new ChatMessage();
        message.setProjectId(project.getId());
        message.setConversationId(chat.getId());
        message.setSequenceNo(sequence);
        message.setRole(role);
        message.setContent(content);
        messages.insert(message);
        return message;
    }

    private Requirement requirement(Project project, ChatMessage source) {
        var requirement = new Requirement();
        requirement.setProjectId(project.getId());
        requirement.setSourceMessageId(source.getId());
        requirement.setTitle("预约约束");
        requirement.setDescription(source.getContent());
        requirements.insert(requirement);
        return requirement;
    }

    private RequirementChange change(Requirement requirement, RequirementChange.ChangeType type) {
        var change = new RequirementChange();
        change.setRequirementId(requirement.getId());
        change.setVersion(requirement.getVersion());
        change.setChangeType(type);
        change.setSnapshot("""
                {"status":"%s","version":%d}
                """.formatted(requirement.getStatus(), requirement.getVersion()));
        changes.insert(change);
        return change;
    }
}
