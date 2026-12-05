package com.mkservice.mkoperation.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class UserInvitationStore {
    private final JdbcTemplate jdbc;
    public UserInvitationStore(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public record Invitation(UUID userId, String hash, UUID issuerId, long userVersion,
            long issuerVersion, Instant expiresAt, Instant usedAt) { }

    public Optional<Invitation> find(String hash) {
        return jdbc.query("SELECT * FROM user_invitations WHERE token_hash=?", (rs,n)-> {
            var used=rs.getTimestamp("used_at");
            return new Invitation(rs.getObject("user_id",UUID.class),rs.getString("token_hash"),
                    rs.getObject("issued_by",UUID.class),rs.getLong("user_access_version"),
                    rs.getLong("issuer_access_version"),rs.getTimestamp("expires_at").toInstant(),
                    used==null?null:used.toInstant());
        },hash).stream().findFirst();
    }

    public void issue(UUID user, String hash, UUID issuer, long userVersion, long issuerVersion,
                      Instant now, Instant expires) {
        jdbc.update("""
                INSERT INTO user_invitations(user_id,token_hash,issued_by,user_access_version,
                    issuer_access_version,issued_at,expires_at) VALUES (?,?,?,?,?,?,?)
                ON CONFLICT(user_id) DO UPDATE SET token_hash=EXCLUDED.token_hash,
                    issued_by=EXCLUDED.issued_by,user_access_version=EXCLUDED.user_access_version,
                    issuer_access_version=EXCLUDED.issuer_access_version,issued_at=EXCLUDED.issued_at,
                    expires_at=EXCLUDED.expires_at,used_at=NULL
                """,user,hash,issuer,userVersion,issuerVersion,Timestamp.from(now),Timestamp.from(expires));
    }

    public boolean consume(UUID user, String hash, Instant now) {
        return jdbc.update("UPDATE user_invitations SET used_at=? WHERE user_id=? AND token_hash=? AND used_at IS NULL AND expires_at>?",
                Timestamp.from(now),user,hash,Timestamp.from(now))==1;
    }
}
