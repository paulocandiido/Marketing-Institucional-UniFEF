package com.mkservice.mkoperation.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class MetaConnectionStore {
    private final JdbcTemplate jdbc;
    public MetaConnectionStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Optional<Connection> find(UUID accountId, boolean lock) {
        return jdbc.query("SELECT * FROM instagram_connections WHERE account_id = ?" + (lock ? " FOR UPDATE" : ""),
                (rs, row) -> connection(rs), accountId).stream().findFirst();
    }

    public void save(UUID accountId, String userId, String username, byte[] ciphertext, Instant issuedAt,
            Instant expiresAt, Set<String> scopes, UUID actorId, Instant now) {
        jdbc.update("""
                INSERT INTO instagram_connections(account_id,instagram_user_id,username,token_ciphertext,
                  token_issued_at,token_expires_at,granted_scopes,connected_by,connected_at,last_verified_at,status,revision)
                VALUES (?,?,?,?,?,?,?,?,?,?,'CONNECTED',0)
                ON CONFLICT (account_id) DO UPDATE SET instagram_user_id=EXCLUDED.instagram_user_id,
                  username=EXCLUDED.username,token_ciphertext=EXCLUDED.token_ciphertext,
                  token_issued_at=EXCLUDED.token_issued_at,token_expires_at=EXCLUDED.token_expires_at,
                  granted_scopes=EXCLUDED.granted_scopes,connected_by=EXCLUDED.connected_by,
                  connected_at=EXCLUDED.connected_at,last_verified_at=EXCLUDED.last_verified_at,
                  status='CONNECTED',revision=instagram_connections.revision+1
                """, accountId, userId, username, ciphertext, Timestamp.from(issuedAt), Timestamp.from(expiresAt),
                scopes.stream().sorted().collect(Collectors.joining(",")), actorId, Timestamp.from(now), Timestamp.from(now));
    }

    public boolean requireReauthorization(UUID accountId, long revision) {
        return jdbc.update("UPDATE instagram_connections SET token_ciphertext=NULL,status='REAUTH_REQUIRED',revision=revision+1 "
                + "WHERE account_id=? AND revision=?", accountId, revision) > 0;
    }

    public boolean invalidate(UUID accountId) {
        jdbc.update("DELETE FROM instagram_oauth_states WHERE account_id=?", accountId);
        return jdbc.update("DELETE FROM instagram_connections WHERE account_id=?", accountId) > 0;
    }

    public void createState(String stateHash, String sessionHash, UUID userId, long accessVersion,
            UUID accountId, long accountVersion, String username, Instant expiresAt) {
        jdbc.update("DELETE FROM instagram_oauth_states WHERE expires_at <= ?", Timestamp.from(Instant.now()));
        jdbc.update("DELETE FROM instagram_oauth_states WHERE account_id=? AND user_id=? AND session_hash=?",
                accountId, userId, sessionHash);
        jdbc.update("""
                INSERT INTO instagram_oauth_states(state_hash,session_hash,user_id,access_version,
                    account_id,account_version,username,expires_at) VALUES (?,?,?,?,?,?,?,?)
                """, stateHash, sessionHash, userId, accessVersion, accountId, accountVersion, username, Timestamp.from(expiresAt));
    }

    public Optional<State> consumeState(String stateHash, String sessionHash, UUID userId, long accessVersion) {
        return jdbc.query("""
                DELETE FROM instagram_oauth_states WHERE state_hash=? AND session_hash=? AND user_id=?
                  AND access_version=? AND expires_at > ? RETURNING *
                """, (rs, row) -> new State(rs.getObject("account_id", UUID.class), rs.getLong("account_version"),
                        rs.getString("username"), rs.getLong("access_version")),
                stateHash, sessionHash, userId, accessVersion, Timestamp.from(Instant.now())).stream().findFirst();
    }

    private static Connection connection(ResultSet rs) throws SQLException {
        return new Connection(rs.getObject("account_id", UUID.class), rs.getString("instagram_user_id"),
                rs.getString("username"), rs.getBytes("token_ciphertext"), rs.getTimestamp("token_issued_at").toInstant(),
                rs.getTimestamp("token_expires_at").toInstant(),
                Set.copyOf(Arrays.asList(rs.getString("granted_scopes").split(","))),
                rs.getTimestamp("last_verified_at").toInstant(), rs.getString("status"), rs.getLong("revision"));
    }

    public record State(UUID accountId, long accountVersion, String username, long accessVersion) { }

    public record Connection(UUID accountId, String instagramUserId, String username, byte[] ciphertext,
            Instant issuedAt, Instant expiresAt, Set<String> scopes, Instant lastVerifiedAt, String storedStatus, long revision) {
        public String status(boolean enabled, String currentUsername, boolean eligible) {
            if (!enabled) { return "DISABLED"; }
            if (!eligible || !username.equals(currentUsername) || !"CONNECTED".equals(storedStatus) || ciphertext == null) {
                return "REAUTH_REQUIRED";
            }
            return expiresAt.isAfter(Instant.now()) ? "CONNECTED" : "EXPIRED";
        }
        @Override public String toString() { return "InstagramConnection[credentials=redacted]"; }
    }
}
