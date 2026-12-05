package com.mkservice.mkoperation;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Runs only against an explicitly configured, local PostgreSQL test database. */
@EnabledIfEnvironmentVariable(named = "MKOP_TEST_DB_URL", matches = ".+")
class SchemaMigrationIntegrationTests {

    private static final String SYNTHETIC_HASH = "schema-test-placeholder-hash";

    private Connection connection;
    private String schemaName;

    @BeforeEach
    void migrateIsolatedSchema() throws SQLException, IOException {
        String jdbcUrl = System.getenv("MKOP_TEST_DB_URL");
        validateTestDatabaseUrl(jdbcUrl);

        Properties properties = new Properties();
        String username = System.getenv("MKOP_TEST_DB_USERNAME");
        properties.setProperty("user", username == null || username.isBlank() ? "codex_test" : username);
        String password = System.getenv("MKOP_TEST_DB_PASSWORD");
        if (password != null) {
            properties.setProperty("password", password);
        }

        connection = DriverManager.getConnection(jdbcUrl, properties);
        connection.setAutoCommit(true);
        schemaName = "mkop_test_" + UUID.randomUUID().toString().replace("-", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE SCHEMA " + schemaName);
        }
        connection.setSchema(schemaName);

        try (InputStream migration = getClass().getResourceAsStream(
                "/db/migration/V1__create_access_foundation.sql")) {
            assertNotNull(migration, "A migração inicial deve estar no classpath");
            try (Statement statement = connection.createStatement()) {
                statement.execute(new String(migration.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }

    @AfterEach
    void removeIsolatedSchema() throws SQLException {
        if (connection == null) {
            return;
        }
        try (Connection database = connection) {
            if (schemaName != null) {
                try (Statement statement = database.createStatement()) {
                    statement.execute("DROP SCHEMA " + schemaName + " CASCADE");
                }
            }
        }
    }

    @Test
    void createsEmptyTablesAndInitialAccessVersion() throws SQLException {
        for (String table : List.of("app_users", "courses", "user_courses", "audit_logs")) {
            assertEquals(0L, queryLong("SELECT COUNT(*) FROM " + table));
        }

        insertUser(UUID.randomUUID(), "person@example.invalid", "MANAGEMENT");
        assertEquals(0L, queryLong("SELECT access_version FROM app_users"));
        assertSqlState("23514", () -> execute("UPDATE app_users SET access_version = -1"));
    }

    @Test
    void requiresNormalizedUniqueEmailsAndKnownRoles() throws SQLException {
        insertUser(UUID.randomUUID(), "person@example.invalid", "MARKETING");

        assertSqlState("23505", () -> insertUser(
                UUID.randomUUID(), "person@example.invalid", "MARKETING"));
        assertSqlState("23514", () -> insertUser(
                UUID.randomUUID(), "Other@example.invalid", "MARKETING"));
        assertSqlState("23514", () -> insertUser(
                UUID.randomUUID(), " other@example.invalid ", "MARKETING"));
        assertSqlState("23514", () -> insertUser(
                UUID.randomUUID(), "other@example.invalid", "ADMIN"));
    }

    @Test
    void requiresNormalizedUniqueUsernameAndNonblankPasswordHash() throws SQLException {
        insertUser(UUID.randomUUID(), "first@example.invalid", "MANAGEMENT", "first.user", SYNTHETIC_HASH);

        assertSqlState("23505", () -> insertUser(UUID.randomUUID(), "second@example.invalid",
                "MARKETING", "first.user", SYNTHETIC_HASH));
        assertSqlState("23514", () -> insertUser(UUID.randomUUID(), "second@example.invalid",
                "MARKETING", "Second.User", SYNTHETIC_HASH));
        assertSqlState("23514", () -> insertUser(UUID.randomUUID(), "second@example.invalid",
                "MARKETING", " second.user ", SYNTHETIC_HASH));
        assertSqlState("23514", () -> insertUser(UUID.randomUUID(), "second@example.invalid",
                "MARKETING", "", SYNTHETIC_HASH));
        assertSqlState("23502", () -> insertUser(UUID.randomUUID(), "second@example.invalid",
                "MARKETING", null, SYNTHETIC_HASH));
        assertSqlState("23514", () -> insertUser(UUID.randomUUID(), "second@example.invalid",
                "MARKETING", "second.user", "   "));
        assertSqlState("23502", () -> insertUser(UUID.randomUUID(), "second@example.invalid",
                "MARKETING", "second.user", null));
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM app_users"));
    }

    @Test
    void protectsCourseAssignmentsWithForeignKeysAndUniquePairs() throws SQLException {
        UUID userId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        insertUser(userId, "coordinator@example.invalid", "COORDINATION");
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO courses (id, name, active, created_at, version) VALUES (?, ?, true, CURRENT_TIMESTAMP, 0)")) {
            statement.setObject(1, courseId);
            statement.setString(2, "Curso de teste");
            statement.executeUpdate();
        }

        insertUserCourse(userId, courseId);
        assertSqlState("23505", () -> insertUserCourse(userId, courseId));
        assertSqlState("23503", () -> insertUserCourse(UUID.randomUUID(), courseId));
        assertSqlState("23503", () -> insertUserCourse(userId, UUID.randomUUID()));
    }

    @Test
    void allowsAuditInsertsAndRejectsChangesDeletionAndTruncation() throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO audit_logs (id, actor_id, action, resource_type, resource_id, details, created_at)
                VALUES (?, NULL, 'TEST_CREATED', 'User', ?, 'Teste de integridade', CURRENT_TIMESTAMP)
                """)) {
            statement.setObject(1, UUID.randomUUID());
            statement.setObject(2, UUID.randomUUID());
            statement.executeUpdate();
        }

        assertSqlState("42501", () -> execute("UPDATE audit_logs SET details = 'Alterado'"));
        assertSqlState("42501", () -> execute("DELETE FROM audit_logs"));
        assertSqlState("42501", () -> execute("TRUNCATE TABLE audit_logs"));
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM audit_logs"));
    }

    @Test
    void registryMigrationRequiresCourseOrInstitutionalBindingAndValidForeignKeys() throws Exception {
        applyAccountMigration();
        UUID actor = UUID.randomUUID();
        UUID course = UUID.randomUUID();
        insertUser(actor, "registry@example.invalid", "MANAGEMENT");
        insertCourse(course);
        assertSqlState("23514", () -> insertAccount("COURSE", null, "missing_course", actor));
        assertSqlState("23514", () -> insertAccount("INSTITUTIONAL", course, "unexpected_course", actor));
        assertSqlState("23514", () -> insertAccount("UNKNOWN", null, "unknown_kind", actor));
        assertSqlState("23503", () -> insertAccount("COURSE", UUID.randomUUID(), "missing_fk", actor));
        assertSqlState("23503", () -> insertAccount("COURSE", course, "missing_actor", UUID.randomUUID()));
        insertAccount("COURSE", course, "course_one", actor);
        insertAccount("COURSE", course, "course_two", actor);
        assertEquals(2L, queryLong("SELECT COUNT(*) FROM instagram_accounts"));
    }

    @Test
    void registryMigrationEnforcesOneInstitutionalProfileAndUniqueNormalizedHandles() throws Exception {
        applyAccountMigration();
        UUID actor = UUID.randomUUID();
        UUID course = UUID.randomUUID();
        insertUser(actor, "registry@example.invalid", "MANAGEMENT");
        insertCourse(course);
        insertAccount("INSTITUTIONAL", null, "official", actor);
        assertSqlState("23505", () -> insertAccount("INSTITUTIONAL", null, "second_official", actor));
        execute("UPDATE instagram_accounts SET active = false WHERE username = 'official'");
        assertSqlState("23505", () -> insertAccount("INSTITUTIONAL", null, "second_official", actor));
        assertSqlState("23505", () -> insertAccount("COURSE", course, "official", actor));
        assertSqlState("23514", () -> insertAccount("COURSE", course, "Uppercase", actor));
        assertSqlState("23514", () -> insertAccount("COURSE", course, "with spaces", actor));
        assertSqlState("23514", () -> insertAccount("COURSE", course, "", actor));
        assertSqlState("23514", () -> execute("UPDATE instagram_accounts SET version = -1"));
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM instagram_accounts"));
    }

    @Test
    void registryMigrationDoesNotStoreInstagramSecretsOrConnectionGrants() throws Exception {
        applyAccountMigration();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT COUNT(*) FROM information_schema.columns
                WHERE table_schema = ? AND table_name = 'instagram_accounts'
                  AND column_name IN ('password', 'password_hash', 'token', 'access_token', 'refresh_token')
                """)) {
            statement.setString(1, schemaName);
            try (ResultSet result = statement.executeQuery()) {
                result.next();
                assertEquals(0, result.getInt(1));
            }
        }
    }

    @Test
    void coordinationRoutingUpgradePreservesResultsReceiptsAuditAndSuspension() throws Exception {
        applyAccountMigration();
        applyMigration("V3__create_publication_workflow.sql");
        applyMigration("V4__bind_destination_profile_identity.sql");
        UUID marketing = UUID.randomUUID(), coordinator = UUID.randomUUID(), course = UUID.randomUUID();
        insertUser(marketing, "migration.marketing@example.invalid", "MARKETING");
        insertUser(coordinator, "migration.coordination@example.invalid", "COORDINATION");
        insertCourse(course);
        insertAccount("COURSE", course, "migration_course", marketing);
        UUID account;
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT id FROM instagram_accounts")) {
            result.next(); account = result.getObject(1, UUID.class);
        }
        UUID receipt = UUID.randomUUID(), completed = null;
        for (String status : List.of("SIMULATED", "UNKNOWN", "PENDING_APPROVAL", "SUSPENDED")) {
            UUID publication = UUID.randomUUID(), destination = UUID.randomUUID();
            try (PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO publications(id,title,format,caption,creator_id,origin_role,source_course_id,content_revision,created_at)
                    VALUES (?, 'Legacy request', 'POST', 'Caption', ?, 'COORDINATION', ?, 1, CURRENT_TIMESTAMP)
                    """)) {
                statement.setObject(1, publication); statement.setObject(2, coordinator);
                statement.setObject(3, course); statement.executeUpdate();
            }
            try (PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO publication_destinations(id,publication_id,account_id,account_username,content_revision,
                        caption,fingerprint,required_approver,approval,approved_revision,approved_by,confirmed_revision,status,simulation_id)
                    VALUES (?, ?, ?, 'migration_course', 1, 'Caption', 'fingerprint', 'COORDINATION', ?, 1, ?, 1, ?, ?)
                    """)) {
                statement.setObject(1, destination); statement.setObject(2, publication); statement.setObject(3, account);
                statement.setString(4, status.equals("PENDING_APPROVAL") ? "PENDING" : "APPROVED");
                statement.setObject(5, coordinator); statement.setString(6, status);
                statement.setObject(7, status.equals("SIMULATED") ? receipt : null); statement.executeUpdate();
            }
            if (status.equals("SIMULATED")) { completed = destination; }
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO simulated_publication_receipts(destination_id,simulation_id,created_at) VALUES (?, ?, CURRENT_TIMESTAMP)
                """)) {
            statement.setObject(1, completed); statement.setObject(2, receipt); statement.executeUpdate();
        }
        execute("INSERT INTO audit_logs(id,action,resource_type,resource_id,details,created_at) VALUES ('"
                + UUID.randomUUID() + "','LEGACY_EVENT','PUBLICATION','" + UUID.randomUUID()
                + "','Original audit',CURRENT_TIMESTAMP)");

        applyMigration("V5__route_coordination_requests_through_marketing.sql");

        assertEquals(1L, queryLong("SELECT COUNT(*) FROM publication_destinations WHERE status='SIMULATED' AND simulation_id='" + receipt + "'"));
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM publication_destinations WHERE status='UNKNOWN'"));
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM publication_destinations WHERE status='REQUESTED' AND approval='PENDING' AND confirmed_revision IS NULL"));
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM publication_destinations WHERE status='SUSPENDED' AND approval='PENDING' AND confirmed_revision IS NULL"));
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM simulated_publication_receipts WHERE simulation_id='" + receipt + "'"));
        assertEquals(1L, queryLong("SELECT COUNT(*) FROM audit_logs WHERE details='Original audit'"));
        assertSqlState("42501", () -> execute("DELETE FROM audit_logs"));
    }

    private void applyMigration(String file) throws Exception {
        try (InputStream migration = getClass().getResourceAsStream("/db/migration/" + file)) {
            assertNotNull(migration);
            try (Statement statement = connection.createStatement()) {
                statement.execute(new String(migration.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }

    private void applyAccountMigration() throws Exception {
        try (InputStream migration = getClass().getResourceAsStream(
                "/db/migration/V2__create_instagram_account_registry.sql")) {
            assertNotNull(migration);
            try (Statement statement = connection.createStatement()) {
                statement.execute(new String(migration.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }

    private void insertCourse(UUID id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO courses (id, name, active, created_at, version) VALUES (?, 'Curso', true, CURRENT_TIMESTAMP, 0)")) {
            statement.setObject(1, id);
            statement.executeUpdate();
        }
    }

    private void insertAccount(String type, UUID course, String username, UUID actor) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO instagram_accounts
                  (id, account_type, course_id, username, display_name, active, registered_by, created_at, version)
                VALUES (?, ?, ?, ?, 'Perfil', true, ?, CURRENT_TIMESTAMP, 0)
                """)) {
            statement.setObject(1, UUID.randomUUID());
            statement.setString(2, type);
            statement.setObject(3, course);
            statement.setString(4, username);
            statement.setObject(5, actor);
            statement.executeUpdate();
        }
    }

    private void insertUser(UUID id, String email, String role) throws SQLException {
        insertUser(id, email, role, "user_" + id.toString().replace("-", ""), SYNTHETIC_HASH);
    }

    private void insertUser(UUID id, String email, String role, String username, String passwordHash) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO app_users
                    (id, name, email, role, active, username, password_hash, created_at, version)
                VALUES (?, 'Pessoa de teste', ?, ?, true, ?, ?, CURRENT_TIMESTAMP, 0)
                """)) {
            statement.setObject(1, id);
            statement.setString(2, email);
            statement.setString(3, role);
            statement.setString(4, username);
            statement.setString(5, passwordHash);
            statement.executeUpdate();
        }
    }

    private void insertUserCourse(UUID userId, UUID courseId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO user_courses (id, user_id, course_id) VALUES (?, ?, ?)")) {
            statement.setObject(1, UUID.randomUUID());
            statement.setObject(2, userId);
            statement.setObject(3, courseId);
            statement.executeUpdate();
        }
    }

    private long queryLong(String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            if (!result.next()) {
                throw new SQLException("A consulta de validação não retornou resultado");
            }
            return result.getLong(1);
        }
    }

    private void execute(String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private void assertSqlState(String expected, SqlOperation operation) {
        SQLException exception = assertThrows(SQLException.class, operation::run);
        assertEquals(expected, exception.getSQLState());
    }

    private static void validateTestDatabaseUrl(String jdbcUrl) {
        if (jdbcUrl == null || !jdbcUrl.startsWith("jdbc:postgresql://")) {
            throw new IllegalArgumentException("MKOP_TEST_DB_URL deve usar PostgreSQL local isolado");
        }
        URI address = URI.create(jdbcUrl.substring("jdbc:".length()));
        String host = address.getHost();
        String path = address.getPath();
        if (host == null || !List.of("localhost", "127.0.0.1", "[::1]", "::1").contains(host)
                || path == null || !path.matches("/mkoperation_test[A-Za-z0-9_]*")
                || address.getRawUserInfo() != null || address.getRawQuery() != null
                || address.getRawFragment() != null) {
            throw new IllegalArgumentException(
                    "O teste exige host loopback e banco mkoperation_test*, sem credenciais ou parâmetros na URL");
        }
    }

    @FunctionalInterface
    private interface SqlOperation {
        void run() throws SQLException;
    }
}
