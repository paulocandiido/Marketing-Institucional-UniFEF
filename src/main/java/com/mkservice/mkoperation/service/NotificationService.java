package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.domain.Role;
import com.mkservice.mkoperation.domain.User;
import com.mkservice.mkoperation.security.CurrentActor;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class NotificationService {
    private final JdbcTemplate jdbc;private final CurrentActor actor;
    private final OperationsHealthService operations;
    public NotificationService(JdbcTemplate jdbc,CurrentActor actor,OperationsHealthService operations){this.jdbc=jdbc;this.actor=actor;this.operations=operations;}
    public record Item(String key,UUID publicationId,String title,String username,String message,String severity) { }
    public record Inbox(List<Item> items,boolean hasMore) { }
    private static final String KEY="md5(concat_ws('|',d.id,d.content_revision,d.status,d.approval,d.approved_at,d.last_attempt_at))";
    private static final String PROBLEMS="(d.status IN ('FAILED','UNKNOWN') OR d.approval='REJECTED' OR (d.status='SUSPENDED' AND d.problem IS NOT NULL))";
    private static final String PENDING="d.approval='PENDING' AND d.status IN ('PENDING_APPROVAL','SUSPENDED') AND d.approval_requested_by IS NOT NULL";
    private static final String DECIDED="(d.status='READY' AND d.approval='APPROVED')";
    private String scope(User user,List<Object> args){
        if(user.getRole()==Role.MANAGEMENT)return "((d.required_approver='MANAGEMENT' AND "+PENDING+") OR "+PROBLEMS+")";
        if(user.getRole()==Role.MARKETING)return "("+PROBLEMS+" OR "+DECIDED+" OR d.status='REQUESTED')";
        args.add(user.getId());args.add(user.getId());args.add(user.getId());
        return "((p.creator_id=? AND EXISTS(SELECT 1 FROM user_courses own JOIN courses c ON c.id=own.course_id WHERE own.user_id=? AND c.id=p.source_course_id AND c.active) AND ("+PROBLEMS+" OR "+DECIDED+"))"
                +" OR (d.required_approver='COORDINATION' AND "+PENDING+" AND EXISTS(SELECT 1 FROM user_courses uc JOIN courses c ON c.id=uc.course_id WHERE uc.user_id=? AND c.id=a.course_id AND c.active)))";
    }
    private List<Item> query(User user,String key,int limit){
        List<Object> args=new ArrayList<>();String visible=scope(user,args);
        String sql="SELECT "+KEY+" event_key,p.id,p.title,d.account_username,d.status,d.approval FROM publication_destinations d JOIN publications p ON p.id=d.publication_id JOIN instagram_accounts a ON a.id=d.account_id WHERE d.current AND "+visible;
        if(key==null){sql+=" AND NOT EXISTS(SELECT 1 FROM notification_reads n WHERE n.user_id=? AND n.event_key="+KEY+")";args.add(user.getId());}
        else{sql+=" AND "+KEY+"=?";args.add(key);}
        sql+=" ORDER BY COALESCE(d.last_attempt_at,d.approved_at,p.created_at) DESC,d.id LIMIT ?";args.add(limit);
        return jdbc.query(sql,(r,n)->{
            String status=r.getString("status"),approval=r.getString("approval");
            String message=status.equals("UNKNOWN")?"Confira o resultado do envio antes de reenviar":status.equals("FAILED")?"O envio falhou":approval.equals("REJECTED")?"O pedido foi reprovado":status.equals("SUSPENDED")?"O envio está suspenso":status.equals("REQUESTED")?"Nova solicitação aguardando o Marketing":approval.equals("APPROVED")?"Aprovação recebida; confira o próximo passo":"Há um pedido para você aprovar";
            return new Item(r.getString("event_key"),r.getObject("id",UUID.class),r.getString("title"),r.getString("account_username"),message,Set.of("UNKNOWN","FAILED","SUSPENDED").contains(status)||approval.equals("REJECTED")?"warning":"info");
        },args.toArray());
    }
    @Transactional(readOnly=true)
    public Inbox inbox(){var user=actor.requireUser();var list=new ArrayList<Item>();for(var item:operational(user)){if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM notification_reads WHERE user_id=? AND event_key=?)",Boolean.class,user.getId(),item.key())))list.add(item);}list.addAll(query(user,null,21));return new Inbox(list.stream().limit(20).toList(),list.size()>20);}
    public void read(String key){
        User user=actor.requireUser();
        if(key==null||!key.matches("[a-f0-9]{32}")||query(user,key,1).isEmpty()&&operational(user).stream().noneMatch(i->i.key().equals(key)))throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Aviso não encontrado.");
        jdbc.update("INSERT INTO notification_reads(user_id,event_key) VALUES(?,?) ON CONFLICT DO NOTHING",user.getId(),key);
    }
    private List<Item> operational(User user){
        var list=new ArrayList<Item>();
        if(user.getRole()!=Role.COORDINATION)list.addAll(jdbc.query("SELECT a.username,c.status,c.token_expires_at FROM instagram_connections c JOIN instagram_accounts a ON a.id=c.account_id WHERE a.active AND (c.status IN ('EXPIRED','REAUTH_REQUIRED') OR c.status='CONNECTED' AND c.token_expires_at<CURRENT_TIMESTAMP+INTERVAL '7 days') ORDER BY c.token_expires_at LIMIT 20",(r,n)->{
            String username=r.getString("username"),status=r.getString("status");var expiry=r.getTimestamp("token_expires_at");
            String key=UUID.nameUUIDFromBytes(("connection:"+username+":"+status+":"+expiry).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString().replace("-","");
            return new Item(key,null,"Conexão Instagram",username,"A autorização do perfil vence em breve ou precisa ser renovada. Confira a conexão.","warning");
        }));
        if(user.getRole()!=Role.MANAGEMENT)return list;
        var health=operations.health();
        for(var worker:health.workers())if(Set.of("FAILED","STALE","DELAYED").contains(worker.state()))list.add(operation("worker:"+worker.name()+":"+worker.state()+":"+worker.lastSuccess(),"Agendador "+(worker.name().equals("REAL")?"Instagram":"de simulação")+" precisa de atenção. Confira Proteção dos dados."));
        if(health.storage().nearingLimit())list.add(operation("storage:"+health.storage().usedBytes()+":"+health.storage().limitBytes(),"O armazenamento está perto do limite"));
        if(Set.of("FAILED","STALE","UNAVAILABLE").contains(health.backup().state()))list.add(operation("backup:"+health.backup().state()+":"+health.backup().lastSuccess(),health.backup().message()));
        return list;
    }
    private Item operation(String key,String message){return new Item(UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString().replace("-",""),null,"Proteção dos dados","",message,"warning");}
}
