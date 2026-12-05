package com.mkservice.mkoperation.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Transactional workflow and queue storage. SQL parameters are always bound. */
@Repository
public class PublicationStore {
    private final JdbcTemplate jdbc;
    public PublicationStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public record Publication(UUID id, String title, String format, String caption, UUID creatorId,
            String creatorName, String originRole, UUID sourceCourseId, long revision, Instant createdAt) { }
    public record Media(UUID id, UUID publicationId, long revision, int position, String contentType, byte[] data, String digest) { }
    public record Destination(UUID id, UUID publicationId, UUID accountId, long revision, boolean current,
            String caption, String fingerprint, String requiredApprover, String approval, Long approvedRevision,
            UUID approvedBy, String approvalReason, String status, Instant scheduledAt, UUID confirmedBy,
            Long confirmedAccessVersion, Long confirmedPublishingVersion, Long confirmedRevision, boolean duplicateAcknowledged, String simulationOutcome,
            UUID simulationId, int attemptCount, Instant lastAttemptAt, String problem,
            String username, String displayName, String accountType, UUID courseId, boolean eligible, UUID approvalRequestedBy, String executionMode) { }
    public record Problem(String status, String stage, String code, String message, Instant attemptedAt) { }
    public record RealReceipt(String metaMediaId, String permalink, Instant publishedAt) { }
    public record Completion(String publisherName, Instant completedAt) { }

    public Optional<Publication> publication(UUID id, boolean lock) {
        return jdbc.query("SELECT p.*,u.name AS creator_name FROM publications p JOIN app_users u ON u.id=p.creator_id WHERE p.id=?"
                + (lock ? " FOR UPDATE OF p" : ""), this::mapPublication, id).stream().findFirst();
    }
    private static final String OWN_REQUEST_SCOPE = "p.creator_id=? AND EXISTS(SELECT 1 FROM user_courses uc JOIN courses c ON c.id=uc.course_id WHERE uc.user_id=p.creator_id AND c.id=p.source_course_id AND c.active)";
    private static final String SUCCESSFUL_DESTINATION_SCOPE = "((d.status='SIMULATED' AND d.execution_mode='SIMULATION' AND EXISTS(SELECT 1 FROM simulated_publication_receipts r WHERE r.destination_id=d.id AND r.simulation_id=d.simulation_id)) OR (d.status='PUBLISHED' AND d.execution_mode='REAL' AND EXISTS(SELECT 1 FROM real_publication_receipts r WHERE r.destination_id=d.id)))";
    /** Called only after the workflow has selected destinations visible to the current actor. */
    public Optional<Completion> completion(UUID destination) {
        String sql="SELECT COALESCE(u.name,'Responsável não registrado') AS publisher_name,"
                +" CASE WHEN d.execution_mode='REAL' THEN real.published_at ELSE simulated.created_at END AS completed_at"
                +" FROM publication_destinations d LEFT JOIN app_users u ON u.id=d.confirmed_by"
                +" LEFT JOIN real_publication_receipts real ON real.destination_id=d.id"
                +" LEFT JOIN simulated_publication_receipts simulated ON simulated.destination_id=d.id AND simulated.simulation_id=d.simulation_id"
                +" WHERE d.id=? AND "+SUCCESSFUL_DESTINATION_SCOPE;
        return jdbc.query(sql,(r,n)->new Completion(r.getString("publisher_name"),instant(r,"completed_at")),destination).stream().findFirst();
    }
    private static final String COORDINATION_DESTINATION_SCOPE = "d.current AND c.active AND uc.user_id=? AND ((d.required_approver='COORDINATION' AND d.approval_requested_by IS NOT NULL AND d.status NOT IN ('DRAFT','REQUESTED')) OR "+SUCCESSFUL_DESTINATION_SCOPE+")";
    public List<Publication> list(UUID actor, String role, String view, int page, int size) {
        List<Object> parameters=new java.util.ArrayList<>();String scope="";
        if(view.equals("requests")) {scope=" WHERE "+OWN_REQUEST_SCOPE;parameters.add(actor);}
        else if(view.equals("approvals")) {
            if(role.equals("COORDINATION")) {
                scope=" WHERE EXISTS(SELECT 1 FROM publication_destinations d JOIN instagram_accounts a ON a.id=d.account_id JOIN courses c ON c.id=a.course_id JOIN user_courses uc ON uc.course_id=c.id WHERE d.publication_id=p.id AND d.current AND c.active AND uc.user_id=? AND d.required_approver='COORDINATION' AND d.approval_requested_by IS NOT NULL AND d.approval='PENDING' AND d.status IN ('PENDING_APPROVAL','SUSPENDED'))";
                parameters.add(actor);
            } else {scope=" WHERE EXISTS(SELECT 1 FROM publication_destinations d WHERE d.publication_id=p.id AND d.current AND d.required_approver='MANAGEMENT' AND d.approval='PENDING' AND d.status IN ('PENDING_APPROVAL','SUSPENDED'))";}
        } else if(role.equals("COORDINATION")) {
            scope=" WHERE ("+OWN_REQUEST_SCOPE+") OR EXISTS(SELECT 1 FROM publication_destinations d JOIN instagram_accounts a ON a.id=d.account_id JOIN courses c ON c.id=a.course_id JOIN user_courses uc ON uc.course_id=c.id WHERE d.publication_id=p.id AND "+COORDINATION_DESTINATION_SCOPE+")";
            parameters.add(actor);parameters.add(actor);
        }
        String sql="SELECT p.*,u.name AS creator_name FROM publications p JOIN app_users u ON u.id=p.creator_id"+scope+" ORDER BY p.created_at DESC,p.id LIMIT ? OFFSET ?";
        parameters.add(size+1);parameters.add((long)page*size);
        return jdbc.query(sql,this::mapPublication,parameters.toArray());
    }
    private static final String PUBLISHED_COURSE_SCOPE = "d.current AND c.active"
            + " AND EXISTS(SELECT 1 FROM user_courses uc WHERE uc.course_id=c.id AND uc.user_id=?)"
            + " AND "+SUCCESSFUL_DESTINATION_SCOPE;
    public List<Publication> publishedForCourses(UUID actor, int page, int size) {
        String sql="SELECT p.*,u.name AS creator_name FROM publications p JOIN app_users u ON u.id=p.creator_id"
                + " WHERE EXISTS(SELECT 1 FROM publication_destinations d JOIN instagram_accounts a ON a.id=d.account_id"
                + " JOIN courses c ON c.id=a.course_id WHERE d.publication_id=p.id AND "+PUBLISHED_COURSE_SCOPE+")"
                + " ORDER BY p.created_at DESC,p.id LIMIT ? OFFSET ?";
        return jdbc.query(sql,this::mapPublication,actor,size+1,(long)page*size);
    }
    public void create(UUID id, String title, String format, String caption, UUID creator, String origin, UUID course) {
        jdbc.update("INSERT INTO publications(id,title,format,caption,creator_id,origin_role,source_course_id,content_revision,created_at) VALUES(?,?,?,?,?,?,?,1,CURRENT_TIMESTAMP)", id,title,format,caption,creator,origin,course);
    }
    public void revise(UUID id, String title, String format, String caption, long revision) {
        jdbc.update("UPDATE publications SET title=?,format=?,caption=?,content_revision=? WHERE id=?",title,format,caption,revision,id);
        jdbc.update("UPDATE publication_destinations SET current=false,status=CASE WHEN status IN ('SIMULATED','PUBLISHED','UNKNOWN') THEN status ELSE 'SUSPENDED' END WHERE publication_id=? AND current",id);
    }
    public void addMedia(Media media) {
        jdbc.update("INSERT INTO publication_media(id,publication_id,content_revision,position,content_type,data,digest) VALUES(?,?,?,?,?,?,?)",media.id(),media.publicationId(),media.revision(),media.position(),media.contentType(),media.data(),media.digest());
    }
    public List<Media> media(UUID id, long revision, boolean bytes) {
        return jdbc.query("SELECT id,publication_id,content_revision,position,content_type,"+(bytes?"data":"NULL::bytea AS data")+",digest FROM publication_media WHERE publication_id=? AND content_revision=? ORDER BY position",this::mapMedia,id,revision);
    }
    public Optional<Media> media(UUID id) { return jdbc.query("SELECT * FROM publication_media WHERE id=?",this::mapMedia,id).stream().findFirst(); }
    public void addDestination(UUID id, UUID publication, UUID account, long revision, String caption, String fingerprint, String required) {
        int inserted=jdbc.update("INSERT INTO publication_destinations(id,publication_id,account_id,account_username,content_revision,caption,fingerprint,required_approver,approval,status) SELECT ?,?,a.id,a.username,?,?,?,?,?,'DRAFT' FROM instagram_accounts a WHERE a.id=?",id,publication,revision,caption,fingerprint,required,required.equals("NONE")?"NOT_REQUIRED":"PENDING",account);
        if(inserted!=1){throw new IllegalStateException("Destination account no longer exists");}
    }
    private static final String DESTINATION_SQL = "SELECT d.*,d.account_username AS username,a.display_name,a.account_type,a.course_id,(a.active AND COALESCE(c.active,true) AND a.username=d.account_username) AS eligible FROM publication_destinations d JOIN instagram_accounts a ON a.id=d.account_id LEFT JOIN courses c ON c.id=a.course_id";
    public List<Destination> destinations(UUID publication) { return jdbc.query(DESTINATION_SQL+" WHERE d.publication_id=? AND d.current ORDER BY a.display_name,d.id",this::mapDestination,publication); }
    public List<Destination> publishedDestinations(UUID publication, UUID actor) {
        return jdbc.query(DESTINATION_SQL+" WHERE d.publication_id=? AND "+PUBLISHED_COURSE_SCOPE+" ORDER BY a.display_name,d.id",this::mapDestination,publication,actor);
    }
    public Optional<Destination> destination(UUID id, boolean lock) { return jdbc.query(DESTINATION_SQL+" WHERE d.id=?"+(lock?" FOR UPDATE OF d":""),this::mapDestination,id).stream().findFirst(); }
    public int requestPublication(UUID publication) {
        return jdbc.update("UPDATE publication_destinations SET status='REQUESTED' WHERE publication_id=? AND current AND status='DRAFT'",publication);
    }
    public int submit(UUID publication, UUID marketingActor) {
        return jdbc.update("UPDATE publication_destinations SET status=CASE WHEN required_approver='NONE' THEN 'READY' ELSE 'PENDING_APPROVAL' END,approval_requested_by=? WHERE publication_id=? AND current AND status IN ('DRAFT','REQUESTED')",marketingActor,publication);
    }
    public void decide(UUID id, boolean approve, UUID actor, long revision, String reason) {
        jdbc.update("UPDATE publication_destinations SET approval=?,approved_by=?,approved_revision=?,approval_reason=?,approved_at=CURRENT_TIMESTAMP,status=CASE WHEN status='SUSPENDED' THEN status ELSE ? END WHERE id=?",approve?"APPROVED":"REJECTED",actor,revision,reason,approve?"READY":"PENDING_APPROVAL",id);
    }
    public boolean duplicate(String accountUsername, String fingerprint, UUID excluding) {
        return duplicate(accountUsername, fingerprint, excluding, "SIMULATION");
    }
    public boolean duplicate(String accountUsername, String fingerprint, UUID excluding, String mode) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM publication_destinations WHERE account_username=? AND fingerprint=? AND execution_mode=? AND status=? AND id<>?)",Boolean.class,accountUsername,fingerprint,mode,mode.equals("REAL")?"PUBLISHED":"SIMULATED",excluding));
    }
    public boolean unresolved(String accountUsername, String fingerprint, UUID excluding) {
        return unresolved(accountUsername, fingerprint, excluding, "SIMULATION");
    }
    public boolean unresolved(String accountUsername, String fingerprint, UUID excluding, String mode) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM publication_destinations WHERE account_username=? AND fingerprint=? AND execution_mode=? AND status IN ('UNKNOWN','SENDING') AND id<>?)",Boolean.class,accountUsername,fingerprint,mode,excluding));
    }
    public void schedule(UUID id, UUID actor, long accessVersion, long publishingVersion, long revision, Instant when, boolean acknowledge, String outcome) {
        schedule(id,actor,accessVersion,publishingVersion,revision,when,acknowledge,outcome,"SIMULATION");
    }
    public void schedule(UUID id, UUID actor, long accessVersion, long publishingVersion, long revision, Instant when, boolean acknowledge, String outcome, String mode) {
        jdbc.update("UPDATE publication_destinations SET status='SCHEDULED',scheduled_at=?,confirmed_by=?,confirmed_access_version=?,confirmed_publishing_version=?,confirmed_revision=?,duplicate_acknowledged=?,simulation_outcome=?,execution_mode=?,scheduled_execution=false,problem=NULL WHERE id=?",java.sql.Timestamp.from(when),actor,accessVersion,publishingVersion,revision,acknowledge,outcome,mode,id);
    }
    public void markScheduledExecution(UUID id,boolean scheduled){jdbc.update("UPDATE publication_destinations SET scheduled_execution=? WHERE id=?",scheduled,id);}
    public boolean scheduledExecution(UUID id){return Boolean.TRUE.equals(jdbc.queryForObject("SELECT scheduled_execution FROM publication_destinations WHERE id=?",Boolean.class,id));}
    public List<UUID> due() { return jdbc.queryForList("SELECT id FROM publication_destinations WHERE current AND status='SCHEDULED' AND scheduled_at<=CURRENT_TIMESTAMP ORDER BY scheduled_at,id LIMIT 30",UUID.class); }
    public List<UUID> dueReal() { return jdbc.queryForList("SELECT id FROM publication_destinations WHERE current AND execution_mode='REAL' AND status='SCHEDULED' AND scheduled_at<=CURRENT_TIMESTAMP ORDER BY scheduled_at,id LIMIT 10",UUID.class); }
    public void suspend(UUID publication) {
        jdbc.update("UPDATE publication_destinations SET status='SUSPENDED',problem='Envio suspenso.' WHERE publication_id=? AND current AND status NOT IN ('SIMULATED','PUBLISHED','UNKNOWN')",publication);
    }
    public UUID receipt(UUID destination) {
        jdbc.update("INSERT INTO simulated_publication_receipts(destination_id,simulation_id,created_at) VALUES(?,?,CURRENT_TIMESTAMP) ON CONFLICT(destination_id) DO NOTHING",destination,UUID.randomUUID());
        return jdbc.queryForObject("SELECT simulation_id FROM simulated_publication_receipts WHERE destination_id=?",UUID.class,destination);
    }
    public Optional<UUID> existingReceipt(UUID destination) { return jdbc.queryForList("SELECT simulation_id FROM simulated_publication_receipts WHERE destination_id=?",UUID.class,destination).stream().findFirst(); }
    public Optional<RealReceipt> realReceipt(UUID destination) {
        return jdbc.query("SELECT meta_media_id,permalink,published_at FROM real_publication_receipts WHERE destination_id=?",
                (r,n)->new RealReceipt(r.getString("meta_media_id"),r.getString("permalink"),r.getTimestamp("published_at").toInstant()),destination).stream().findFirst();
    }
    public void result(UUID destination, String status, UUID receipt, String stage, String code, String message, boolean attempted) {
        jdbc.update("UPDATE publication_destinations SET status=?,simulation_id=?,problem=?,last_attempt_at=CURRENT_TIMESTAMP,attempt_count=attempt_count+? WHERE id=?",status,receipt,status.equals("SIMULATED")?null:message,attempted?1:0,destination);
        jdbc.update("INSERT INTO publication_attempts(id,destination_id,status,stage,code,message,attempted_at) VALUES(?,?,?,?,?,?,CURRENT_TIMESTAMP)",UUID.randomUUID(),destination,status,stage,code,message);
    }
    public List<Problem> problems(UUID destination) {
        return jdbc.query("SELECT status,stage,code,message,attempted_at FROM publication_attempts WHERE destination_id=? ORDER BY attempted_at DESC LIMIT 20",(r,n)->new Problem(r.getString("status"),r.getString("stage"),r.getString("code"),r.getString("message"),r.getTimestamp("attempted_at").toInstant()),destination);
    }
    private Publication mapPublication(ResultSet r,int row) throws SQLException { return new Publication(uuid(r,"id"),r.getString("title"),r.getString("format"),r.getString("caption"),uuid(r,"creator_id"),r.getString("creator_name"),r.getString("origin_role"),uuid(r,"source_course_id"),r.getLong("content_revision"),instant(r,"created_at")); }
    private Media mapMedia(ResultSet r,int row) throws SQLException { return new Media(uuid(r,"id"),uuid(r,"publication_id"),r.getLong("content_revision"),r.getInt("position"),r.getString("content_type"),r.getBytes("data"),r.getString("digest")); }
    private Destination mapDestination(ResultSet r,int row) throws SQLException { return new Destination(uuid(r,"id"),uuid(r,"publication_id"),uuid(r,"account_id"),r.getLong("content_revision"),r.getBoolean("current"),r.getString("caption"),r.getString("fingerprint"),r.getString("required_approver"),r.getString("approval"),r.getObject("approved_revision",Long.class),uuid(r,"approved_by"),r.getString("approval_reason"),r.getString("status"),instant(r,"scheduled_at"),uuid(r,"confirmed_by"),r.getObject("confirmed_access_version",Long.class),r.getObject("confirmed_publishing_version",Long.class),r.getObject("confirmed_revision",Long.class),r.getBoolean("duplicate_acknowledged"),r.getString("simulation_outcome"),uuid(r,"simulation_id"),r.getInt("attempt_count"),instant(r,"last_attempt_at"),r.getString("problem"),r.getString("username"),r.getString("display_name"),r.getString("account_type"),uuid(r,"course_id"),r.getBoolean("eligible"),uuid(r,"approval_requested_by"),r.getString("execution_mode")); }
    private static UUID uuid(ResultSet r,String column)throws SQLException{return r.getObject(column,UUID.class);}
    private static Instant instant(ResultSet r,String column)throws SQLException{var value=r.getTimestamp(column);return value==null?null:value.toInstant();}
}
