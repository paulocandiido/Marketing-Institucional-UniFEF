package com.mkservice.mkoperation.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RealPublicationStore {
    private final JdbcTemplate jdbc;
    public RealPublicationStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public record Attempt(UUID destinationId, UUID key, long connectionRevision, String instagramUserId,
            String containerId, String state, Instant startedAt, Instant updatedAt) { }
    public Optional<Attempt> find(UUID id, boolean lock) {
        return jdbc.query("SELECT * FROM real_publication_attempts WHERE destination_id=?" + (lock ? " FOR UPDATE" : ""),
                (rs, n) -> new Attempt(rs.getObject("destination_id", UUID.class), rs.getObject("attempt_key", UUID.class),
                        rs.getLong("connection_revision"), rs.getString("instagram_user_id"), rs.getString("container_id"),
                        rs.getString("state"), rs.getTimestamp("started_at").toInstant(), rs.getTimestamp("last_updated_at").toInstant()),
                id).stream().findFirst();
    }
    public Attempt claim(UUID id, long connectionRevision, String instagramUserId) {
        UUID key = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO real_publication_attempts(destination_id,attempt_key,connection_revision,instagram_user_id,
                  state,started_at,last_updated_at) VALUES (?,?,?,?,'CLAIMED',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                ON CONFLICT(destination_id) DO UPDATE SET attempt_key=EXCLUDED.attempt_key,
                  connection_revision=EXCLUDED.connection_revision,instagram_user_id=EXCLUDED.instagram_user_id,
                  container_id=NULL,state='CLAIMED',started_at=CURRENT_TIMESTAMP,last_updated_at=CURRENT_TIMESTAMP
                  WHERE real_publication_attempts.state IN ('FAILED','SUSPENDED')
                """, id, key, connectionRevision, instagramUserId);
        var attempt=find(id, true).filter(a -> a.key().equals(key)).orElseThrow(() -> new IllegalStateException("Tentativa já iniciada."));
        jdbc.update("DELETE FROM real_carousel_items WHERE destination_id=?",id);
        return attempt;
    }
    public void container(UUID id, UUID key, String containerId) {
        jdbc.update("UPDATE real_publication_attempts SET container_id=?,state='PREPARING',last_updated_at=CURRENT_TIMESTAMP "
                + "WHERE destination_id=? AND attempt_key=? AND state IN ('CLAIMED','ASSEMBLING')", containerId, id, key);
    }
    public record CarouselItem(int position,UUID mediaId,String containerId) { }
    public void child(UUID id,UUID key,int position,UUID mediaId,String containerId) {
        if(jdbc.update("INSERT INTO real_carousel_items(destination_id,attempt_key,position,media_id,container_id) "
                +"SELECT ?,?,?,?,? WHERE EXISTS (SELECT 1 FROM real_publication_attempts WHERE destination_id=? AND attempt_key=? AND state='CLAIMED')",
                id,key,position,mediaId,containerId,id,key)!=1){throw new IllegalStateException("Preparação interrompida.");}
    }
    public List<CarouselItem> children(UUID id,UUID key) {
        return jdbc.query("SELECT position,media_id,container_id FROM real_carousel_items WHERE destination_id=? AND attempt_key=? ORDER BY position",
                (rs,n)->new CarouselItem(rs.getInt("position"),rs.getObject("media_id",UUID.class),rs.getString("container_id")),id,key);
    }
    public boolean transition(UUID id, UUID key, String expected, String state) {
        return jdbc.update("UPDATE real_publication_attempts SET state=?,last_updated_at=CURRENT_TIMESTAMP "
                + "WHERE destination_id=? AND attempt_key=? AND state=?", state, id, key, expected) == 1;
    }
    public boolean outcome(UUID id, UUID key, String state, String stage, String code, String message) {
        if (jdbc.update("UPDATE real_publication_attempts SET state=?,last_updated_at=CURRENT_TIMESTAMP "
                + "WHERE destination_id=? AND attempt_key=? AND state NOT IN ('PUBLISHED','UNKNOWN') "
                + "AND (?='PUBLISHING' OR state<>'PUBLISHING')", state, id, key, stage) != 1) { return false; }
        jdbc.update("UPDATE publication_destinations SET status=?,problem=?,last_attempt_at=CURRENT_TIMESTAMP "
                + "WHERE id=? AND execution_mode='REAL' AND status<>'PUBLISHED'", state, message, id);
        history(id, state, stage, code, message);
        return true;
    }
    public void sending(UUID id) {
        jdbc.update("UPDATE publication_destinations SET status='SENDING',attempt_count=attempt_count+1,"
                + "last_attempt_at=CURRENT_TIMESTAMP,problem=NULL WHERE id=?", id);
    }
    public void block(UUID id, String message) {
        if(jdbc.update("UPDATE publication_destinations SET status='SUSPENDED',problem=? WHERE id=? AND status='SCHEDULED'", message, id)==1){
            history(id, "SUSPENDED", "VALIDATION", "AUTHORIZATION_RECHECK", message);
        }
    }
    public void published(Attempt attempt, String mediaId, String permalink) {
        jdbc.update("""
                INSERT INTO real_publication_receipts(destination_id,instagram_user_id,meta_media_id,published_at,permalink)
                VALUES (?,?,?,CURRENT_TIMESTAMP,?)
                """, attempt.destinationId(), attempt.instagramUserId(), mediaId, permalink);
        jdbc.update("UPDATE real_publication_attempts SET state='PUBLISHED',last_updated_at=CURRENT_TIMESTAMP "
                + "WHERE destination_id=? AND attempt_key=?", attempt.destinationId(), attempt.key());
        jdbc.update("UPDATE publication_destinations SET status='PUBLISHED',problem=NULL,last_attempt_at=CURRENT_TIMESTAMP "
                + "WHERE id=?", attempt.destinationId());
        history(attempt.destinationId(), "PUBLISHED", "PUBLISHING", "META_CONFIRMED", "Publicação confirmada pela Meta.");
    }
    public void permalink(UUID id, String mediaId, String permalink) {
        jdbc.update("UPDATE real_publication_receipts SET permalink=? WHERE destination_id=? AND meta_media_id=?", permalink, id, mediaId);
    }
    public boolean receiptAssigned(String mediaId){return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM real_publication_receipts WHERE meta_media_id=?)",Boolean.class,mediaId));}
    public boolean reconcile(Attempt attempt,String mediaId,String permalink,Instant publishedAt){
        if(jdbc.update("UPDATE real_publication_attempts SET state='PUBLISHED',last_updated_at=CURRENT_TIMESTAMP WHERE destination_id=? AND attempt_key=? AND state='UNKNOWN'",attempt.destinationId(),attempt.key())!=1)return false;
        jdbc.update("INSERT INTO real_publication_receipts(destination_id,instagram_user_id,meta_media_id,published_at,permalink) VALUES(?,?,?,?,?)",attempt.destinationId(),attempt.instagramUserId(),mediaId,java.sql.Timestamp.from(publishedAt),permalink);
        jdbc.update("UPDATE publication_destinations SET status='PUBLISHED',problem=NULL,last_attempt_at=CURRENT_TIMESTAMP WHERE id=? AND status='UNKNOWN' AND execution_mode='REAL'",attempt.destinationId());
        history(attempt.destinationId(),"PUBLISHED","RECONCILIATION","META_RECEIPT_VERIFIED","Comprovante verificado na Meta e vinculado após conferência humana.");return true;
    }
    public List<UUID> pending() {
        // Brief fast checks avoid making a ready photo wait a full minute. Slow preparations
        // and unavailable responses back off; the database preserves that decision on restart.
        return jdbc.queryForList("""
                SELECT a.destination_id FROM real_publication_attempts a WHERE a.state='PREPARING'
                AND a.last_updated_at < CURRENT_TIMESTAMP - CASE
                    WHEN a.started_at > CURRENT_TIMESTAMP - INTERVAL '30 seconds' THEN INTERVAL '5 seconds'
                    ELSE INTERVAL '60 seconds' END
                AND NOT EXISTS (SELECT 1 FROM publication_attempts h
                    WHERE h.destination_id=a.destination_id AND h.code='META_STATUS_RECHECK_DELAYED'
                    AND h.attempted_at>=a.started_at AND h.attempted_at>CURRENT_TIMESTAMP-INTERVAL '60 seconds')
                ORDER BY a.last_updated_at LIMIT 10
                """, UUID.class);
    }
    public void checked(UUID id, UUID key) {
        jdbc.update("UPDATE real_publication_attempts SET last_updated_at=CURRENT_TIMESTAMP WHERE destination_id=? AND attempt_key=?", id, key);
    }
    public void deferCheck(UUID id, UUID key) {
        if (jdbc.update("UPDATE real_publication_attempts SET last_updated_at=CURRENT_TIMESTAMP "
                + "WHERE destination_id=? AND attempt_key=? AND state='PREPARING'", id, key)==1) {
            history(id,"SENDING","MEDIA","META_STATUS_RECHECK_DELAYED",
                    "Não foi possível consultar a preparação no Instagram. O sistema aguardará antes de consultar novamente; nenhum envio final foi iniciado.");
        }
    }
    public List<UUID> interrupted() {
        return jdbc.queryForList("SELECT destination_id FROM real_publication_attempts WHERE state IN ('CLAIMED','ASSEMBLING','PUBLISHING')", UUID.class);
    }
    private void history(UUID id, String status, String stage, String code, String message) {
        jdbc.update("INSERT INTO publication_attempts(id,destination_id,status,stage,code,message,attempted_at,simulated) "
                + "VALUES(?,?,?,?,?,?,CURRENT_TIMESTAMP,false)", UUID.randomUUID(), id, status, stage, code, message);
    }
}
