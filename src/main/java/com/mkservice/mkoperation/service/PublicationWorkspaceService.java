package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.dto.PublicationDtos.*;
import com.mkservice.mkoperation.domain.Role;
import com.mkservice.mkoperation.domain.AuditLog;
import com.mkservice.mkoperation.repository.AuditLogRepository;
import com.mkservice.mkoperation.repository.PublicationStore;
import com.mkservice.mkoperation.security.CurrentActor;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Secondary workspace queries always consume the workflow's authorized projection. */
@Service
@Transactional
public class PublicationWorkspaceService {
    private final PublicationWorkflow workflow;
    private final PublicationStore store;
    private final CurrentActor actor;
    private final JdbcTemplate jdbc;
    private final AuditLogRepository audit;
    public PublicationWorkspaceService(PublicationWorkflow workflow, PublicationStore store, CurrentActor actor,
            JdbcTemplate jdbc, AuditLogRepository audit) {
        this.workflow=workflow;this.store=store;this.actor=actor;this.jdbc=jdbc;this.audit=audit;
    }
    public record Query(String view,String q,String profile,String person,String status,String format,
            LocalDate from,LocalDate to,int page,int size) { }
    public record MediaItem(UUID id,UUID publicationId,String title,String url,String contentType,int position) { }
    public record MediaPage(List<MediaItem> content,int page,int size,boolean hasNext) { }
    public record Comment(UUID id,UUID destinationId,long revision,String author,String message,Instant createdAt) { }
    private static final ZoneId ZONE=ZoneId.of("America/Sao_Paulo");
    private int size(int size){return Math.max(1,Math.min(100,size));}
    private void validate(Query q){
        if(q.page()<0||q.page()>100000||q.from()!=null&&(q.from().getYear()<1||q.from().getYear()>9999)||q.to()!=null&&(q.to().getYear()<1||q.to().getYear()>9999)||q.from()!=null&&q.to()!=null&&q.from().isAfter(q.to())
                ||!Set.of("all","requests","approvals","published","agenda","report","library").contains(q.view())
                ||List.of(value(q.q()),value(q.profile()),value(q.person()),value(q.status()),value(q.format())).stream().anyMatch(s->s.length()>200))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Filtros inválidos.");
    }
    private String value(String text){return text==null?"":text.strip().toLowerCase(Locale.ROOT);}
    private boolean contains(String text,String query){return value(text).contains(value(query));}
    private boolean inRange(Instant time,Query q){
        return time!=null&&(q.from()==null||!time.isBefore(q.from().atStartOfDay(ZONE).toInstant()))
                &&(q.to()==null||time.isBefore(q.to().plusDays(1).atStartOfDay(ZONE).toInstant()));
    }
    @Transactional(readOnly=true)
    public PublicationPage query(Query q){
        validate(q);actor.requireUser();int size=size(q.size());long skip=(long)q.page()*size;
        var matches=new ArrayList<Detail>();int sourcePage=0;
        // Scan authorized pages before sorting the agenda/report, never filter only the first page.
        while(true){
            var source=q.view().equals("published")?workflow.published(sourcePage,100):workflow.list(sourcePage,100,
                    Set.of("requests","approvals").contains(q.view())?q.view():"all");
            for(var p:source.content()){
                if(!value(q.format()).isEmpty()&&!contains(p.format(),q.format())||!contains(p.creatorName(),q.person()))continue;
                var destinations=p.destinations().stream().filter(d->{
                    if(!contains(d.username()+" "+d.displayName(),q.profile()))return false;
                    if(!value(q.status()).isEmpty()&&!q.status().equalsIgnoreCase("all")
                            &&!(q.status().equalsIgnoreCase("FAILED")?Set.of("FAILED","UNKNOWN").contains(d.status()):d.status().equalsIgnoreCase(q.status())))return false;
                    if(q.view().equals("agenda"))return store.scheduledExecution(d.id())&&inRange(d.scheduledAt(),q);
                    if(q.view().equals("report"))return d.completedAt()!=null&&Set.of("PUBLISHED","SIMULATED").contains(d.status())&&inRange(d.completedAt(),q);
                    return true;
                }).toList();
                if(destinations.isEmpty())continue;
                String text=p.title()+" "+p.caption()+" "+p.creatorName()+" "+destinations.stream().map(d->d.username()+" "+d.displayName()+" "+Objects.toString(d.publisherName(),"")).reduce("",(a,b)->a+" "+b);
                if(!contains(text,q.q())||!Set.of("agenda","report").contains(q.view())&&(q.from()!=null||q.to()!=null)&&!inRange(p.createdAt(),q))continue;
                matches.add(project(p,destinations));
            }
            if(!source.hasNext())break;
            sourcePage++;
        }
        if(q.view().equals("agenda"))matches.sort(Comparator.comparing(p->p.destinations().stream().map(DestinationView::scheduledAt).min(Comparator.naturalOrder()).orElse(Instant.MAX)));
        if(q.view().equals("report"))matches.sort(Comparator.comparing((Detail p)->p.destinations().stream().map(DestinationView::completedAt).max(Comparator.naturalOrder()).orElse(Instant.MIN)).reversed());
        int start=(int)Math.min(skip,matches.size()),end=Math.min(start+size,matches.size());
        return new PublicationPage(matches.subList(start,end),q.page(),size,end<matches.size());
    }
    private Detail project(Detail p,List<DestinationView> d){return new Detail(p.id(),p.title(),p.format(),p.caption(),p.creatorId(),p.creatorName(),p.originRole(),p.sourceCourseId(),p.revision(),p.createdAt(),p.media(),d,p.canEdit(),p.canSubmit(),p.canPublish(),p.canSuspend(),p.simulationEnabled(),p.realPublishingEnabled(),p.realStoryEnabled(),p.realCarouselEnabled(),p.realSchedulingEnabled(),p.realReelEnabled());}
    @Transactional(readOnly=true)
    public MediaPage library(String q,int page,int requestedSize){
        actor.requireUser();if(page<0||page>100000||value(q).length()>200)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Consulta inválida.");
        int size=size(requestedSize);long skip=(long)page*size;long count=0;int scan=0;var items=new ArrayList<MediaItem>();
        while(true){var batch=workflow.list(scan++,100,"all");
            for(var p:batch.content())if(contains(p.title()+" "+p.creatorName(),q))for(var m:p.media()){
                if(count++<skip)continue;items.add(new MediaItem(m.id(),p.id(),p.title(),m.url(),m.contentType(),m.position()));
                if(items.size()>size)return new MediaPage(items.subList(0,size),page,size,true);
            }
            if(!batch.hasNext())return new MediaPage(items,page,size,false);
        }
    }
    public Detail duplicate(UUID id,long revision){
        var user=actor.requireUser();if(user.getRole()==Role.MANAGEMENT)throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var original=workflow.get(id);if(original.revision()!=revision)throw new ResponseStatusException(HttpStatus.CONFLICT,"O conteúdo mudou. Atualize a página.");
        if(user.getRole()==Role.COORDINATION&&!original.creatorId().equals(user.getId()))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var copy=workflow.save(null,new SaveRequest(("Cópia de "+original.title()).substring(0,Math.min(150,9+original.title().length())),original.format(),original.caption(),user.getRole()==Role.COORDINATION?original.sourceCourseId():null,null,
                original.destinations().stream().map(d->new TargetInput(d.accountId(),d.caption(),!d.requiredApprover().equals("NONE"))).toList(),
                original.media().stream().map(m->"library:"+m.id()).toList()),List.of());
        audit.save(new AuditLog(user.getId(),"PUBLICATION_DUPLICATED","PUBLICATION",copy.id(),"source="+id));return copy;
    }
    private Detail visibleDestination(UUID destination){
        var d=store.destination(destination,false).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        var p=workflow.get(d.publicationId());if(p.destinations().stream().noneMatch(v->v.id().equals(destination)))throw new ResponseStatusException(HttpStatus.FORBIDDEN);return p;
    }
    @Transactional(readOnly=true)
    public List<Comment> comments(UUID destination,int page){
        var publication=visibleDestination(destination);if(page<0||page>100000)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var current=publication.destinations().stream().filter(d->d.id().equals(destination)).findFirst().orElseThrow();
        return jdbc.query("SELECT r.*,u.name FROM publication_review_comments r JOIN app_users u ON u.id=r.author_id JOIN publication_destinations d ON d.id=r.destination_id WHERE d.publication_id=? AND d.account_id=? ORDER BY r.created_at DESC,r.id LIMIT 20 OFFSET ?",
                (r,n)->new Comment(r.getObject("id",UUID.class),r.getObject("destination_id",UUID.class),r.getLong("content_revision"),r.getString("name"),r.getString("message"),r.getTimestamp("created_at").toInstant()),publication.id(),current.accountId(),(long)page*20);
    }
    public void comment(UUID destination,long revision,String message){
        var user=actor.requireUser();var p=visibleDestination(destination);
        if(p.revision()!=revision)throw new ResponseStatusException(HttpStatus.CONFLICT,"A versão mudou. Atualize a publicação.");
        if(message==null||message.isBlank()||message.length()>1000)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Escreva até 1000 caracteres.");
        jdbc.update("INSERT INTO publication_review_comments(id,destination_id,content_revision,author_id,message) VALUES(?,?,?,?,?)",UUID.randomUUID(),destination,revision,user.getId(),message.strip());
        audit.save(new AuditLog(user.getId(),"PUBLICATION_REVIEW_COMMENTED","PUBLICATION",p.id(),"destination="+destination+";revision="+revision));
    }
}
