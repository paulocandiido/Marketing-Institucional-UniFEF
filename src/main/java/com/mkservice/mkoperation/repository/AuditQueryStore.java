package com.mkservice.mkoperation.repository;

import com.mkservice.mkoperation.domain.UsernamePolicy;
import com.mkservice.mkoperation.dto.UserDirectoryView;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Read-only projection. Raw audit details, account credentials and request bodies are never selected. */
@Repository
public class AuditQueryStore {
    private final JdbcTemplate jdbc;
    private final Set<String> technicalUsernames;
    public AuditQueryStore(JdbcTemplate jdbc,Environment environment){
        this.jdbc=jdbc;
        String configured=environment.getProperty("mkoperation.directory.technical-usernames","");
        this.technicalUsernames=configured==null||configured.isBlank()?Set.of():Arrays.stream(configured.split(",",-1))
                .map(UsernamePolicy::requireValid).collect(Collectors.toUnmodifiableSet());
    }
    public record Row(UUID id,Instant createdAt,String actorName,String action,String resourceLabel){ }
    public List<Row> find(Instant start,Instant end,String resourceType,UUID actor,UserDirectoryView directory,int page,int size){
        String sql="""
                SELECT a.id,a.created_at,
                  CASE WHEN a.actor_id IS NULL THEN 'Sistema' ELSE COALESCE(person.name,'Pessoa indisponível') END AS actor_name,
                  CASE
                    WHEN a.action='REAL_PUBLICATION_CONFIRMED' AND a.details LIKE '%;destinations=%' THEN 'REAL_PUBLICATION_AUTHORIZED'
                    WHEN a.action='USER_STATUS_CHANGED' AND a.details='active=false' THEN 'USER_ACCESS_REVOKED'
                    WHEN a.action='USER_STATUS_CHANGED' AND a.details='active=true' THEN 'USER_ACCESS_RESTORED'
                    ELSE a.action END AS display_action,
                  CASE WHEN a.action='LOGIN_SUCCEEDED' THEN 'Acesso ao UniFEF Comunica'
                    ELSE CASE a.resource_type
                      WHEN 'USER' THEN 'Usuário: '||COALESCE(target_user.name,'Pessoa indisponível')
                      WHEN 'COURSE' THEN 'Curso: '||COALESCE(course.name,'Curso indisponível')
                      WHEN 'PUBLICATION' THEN 'Publicação: '||COALESCE(publication.title,'Conteúdo indisponível')
                        ||COALESCE(' · @'||destination.account_username,'')
                      WHEN 'SHARED_MEDIA' THEN 'Arquivo temporário do celular'
                      WHEN 'INSTAGRAM_ACCOUNT' THEN 'Instagram: '||COALESCE('@'||account.username,'Perfil indisponível')
                      ELSE 'Registro do sistema' END END AS resource_label
                FROM audit_logs a
                LEFT JOIN app_users person ON person.id=a.actor_id
                LEFT JOIN app_users target_user ON a.resource_type='USER' AND target_user.id=a.resource_id
                LEFT JOIN courses course ON a.resource_type='COURSE' AND course.id=a.resource_id
                LEFT JOIN publications publication ON a.resource_type='PUBLICATION' AND publication.id=a.resource_id
                LEFT JOIN instagram_accounts account ON a.resource_type='INSTAGRAM_ACCOUNT' AND account.id=a.resource_id
                LEFT JOIN publication_destinations destination ON a.resource_type='PUBLICATION'
                  AND destination.publication_id=a.resource_id
                  AND destination.id::text=substring(a.details FROM '(?:^|;)destination=([0-9a-f-]{36})(?:;|$)')
                WHERE a.created_at>=? AND a.created_at<?
                """;
        List<Object> parameters=new ArrayList<>(List.of(Timestamp.from(start),Timestamp.from(end)));
        if(resourceType!=null){sql+=" AND a.resource_type=?";parameters.add(resourceType);}
        if(actor!=null){sql+=" AND a.actor_id=?";parameters.add(actor);}
        if(directory!=UserDirectoryView.ALL){
            if(technicalUsernames.isEmpty()){
                if(directory==UserDirectoryView.TECHNICAL)sql+=" AND false";
            }else{
                // Also omit events targeting a technical user, so its name is not exposed as the reference.
                sql+=(directory==UserDirectoryView.TEAM?" AND NOT EXISTS (":" AND EXISTS (")
                        +"SELECT 1 FROM app_users technical WHERE technical.role='MANAGEMENT' AND technical.username IN ("
                        +String.join(",",Collections.nCopies(technicalUsernames.size(),"?"))+")"
                        +" AND (technical.id=a.actor_id OR (a.resource_type='USER' AND technical.id=a.resource_id)))";
                parameters.addAll(technicalUsernames);
            }
        }
        sql+=" ORDER BY a.created_at DESC,a.id DESC LIMIT ? OFFSET ?";
        parameters.add(size+1);parameters.add((long)page*size);
        return jdbc.query(sql,(rs,n)->new Row(rs.getObject("id",UUID.class),rs.getTimestamp("created_at").toInstant(),
                rs.getString("actor_name"),rs.getString("display_action"),rs.getString("resource_label")),parameters.toArray());
    }
}
