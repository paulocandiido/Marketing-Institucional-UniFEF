package com.mkservice.mkoperation.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PasswordRecoveryStore {
    private final JdbcTemplate jdbc;
    public PasswordRecoveryStore(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public record Link(UUID userId, String hash, UUID issuerId, long userVersion,
            long issuerVersion, Instant expiresAt, Instant usedAt, boolean emergency) { }
    public Optional<Link> find(String hash) {
        return jdbc.query("SELECT * FROM password_recovery_links WHERE token_hash=?",(rs,n)-> {
            var used=rs.getTimestamp("used_at");
            return new Link(rs.getObject("user_id",UUID.class),rs.getString("token_hash"),
                    rs.getObject("issued_by",UUID.class),rs.getLong("user_access_version"),
                    rs.getLong("issuer_access_version"),rs.getTimestamp("expires_at").toInstant(),
                    used==null?null:used.toInstant(),false);
        },hash).stream().findFirst();
    }
    public void issue(UUID user,String hash,UUID issuer,long userVersion,long issuerVersion,Instant now,Instant expires) {
        jdbc.update("""
                INSERT INTO password_recovery_links(user_id,token_hash,issued_by,user_access_version,
                    issuer_access_version,issued_at,expires_at) VALUES(?,?,?,?,?,?,?)
                ON CONFLICT(user_id) DO UPDATE SET token_hash=EXCLUDED.token_hash,issued_by=EXCLUDED.issued_by,
                    user_access_version=EXCLUDED.user_access_version,issuer_access_version=EXCLUDED.issuer_access_version,
                    issued_at=EXCLUDED.issued_at,expires_at=EXCLUDED.expires_at,used_at=NULL
                """,user,hash,issuer,userVersion,issuerVersion,Timestamp.from(now),Timestamp.from(expires));
    }
    public boolean consume(UUID user,String hash,Instant now) {
        return jdbc.update("UPDATE password_recovery_links SET used_at=? WHERE user_id=? AND token_hash=? AND used_at IS NULL AND expires_at>?",
                Timestamp.from(now),user,hash,Timestamp.from(now))==1;
    }
    public Optional<Link> emergency(String hash) {
        return jdbc.query("SELECT * FROM management_recovery_keys WHERE token_hash=?",(rs,n)-> {
            var used=rs.getTimestamp("used_at");var id=rs.getObject("user_id",UUID.class);long version=rs.getLong("user_access_version");
            return new Link(id,rs.getString("token_hash"),id,version,version,rs.getTimestamp("expires_at").toInstant(),used==null?null:used.toInstant(),true);
        },hash).stream().findFirst();
    }
    public void issueEmergency(UUID user,String hash,long version,Instant now,Instant expires){
        jdbc.update("""
            INSERT INTO management_recovery_keys(user_id,token_hash,user_access_version,issued_at,expires_at)
            VALUES(?,?,?,?,?) ON CONFLICT(user_id) DO UPDATE SET token_hash=EXCLUDED.token_hash,
            user_access_version=EXCLUDED.user_access_version,issued_at=EXCLUDED.issued_at,expires_at=EXCLUDED.expires_at,used_at=NULL
            """,user,hash,version,Timestamp.from(now),Timestamp.from(expires));
    }
    public boolean consumeEmergency(UUID user,String hash,Instant now){
        return jdbc.update("UPDATE management_recovery_keys SET used_at=? WHERE user_id=? AND token_hash=? AND used_at IS NULL AND expires_at>?",Timestamp.from(now),user,hash,Timestamp.from(now))==1;
    }
}
