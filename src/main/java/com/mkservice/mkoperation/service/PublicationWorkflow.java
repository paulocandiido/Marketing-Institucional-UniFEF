package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.domain.*;
import com.mkservice.mkoperation.dto.PublicationDtos.*;
import com.mkservice.mkoperation.repository.*;
import com.mkservice.mkoperation.repository.PublicationStore.*;
import com.mkservice.mkoperation.security.CurrentActor;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class PublicationWorkflow {
    private final PublicationStore store;
    private final CurrentActor actor;
    private final InstagramAccountRepository accounts;
    private final UserCourseRepository links;
    private final CourseRepository courses;
    private final AuditLogRepository audit;
    private final MediaSanitizer images;
    private final VideoSanitizer videos;
    private final boolean simulation;
    private final RealPublishingSettings realPublishing;
    private final StorageCapacityService storage;
    private final PublicationApprovalPolicy approvalPolicy;
    private final SharedMediaInbox incoming;
    private final WriteTransaction writes;
    private final UserRepository users;
    public PublicationWorkflow(PublicationStore store, CurrentActor actor, InstagramAccountRepository accounts,
            UserCourseRepository links, CourseRepository courses, AuditLogRepository audit, MediaSanitizer images,
            @Value("${mkoperation.simulation.enabled:false}") boolean simulation, RealPublishingSettings realPublishing, VideoSanitizer videos,StorageCapacityService storage,PublicationApprovalPolicy approvalPolicy,SharedMediaInbox incoming,WriteTransaction writes,UserRepository users) {
        this.store=store;this.actor=actor;this.accounts=accounts;this.links=links;this.courses=courses;
        this.audit=audit;this.images=images;this.simulation=simulation;this.realPublishing=realPublishing;this.videos=videos;
        this.storage=storage;
        this.approvalPolicy=approvalPolicy;
        this.incoming=incoming;this.writes=writes;this.users=users;
    }
    @Transactional(readOnly=true)
    public PublicationPage list(int page,int size,String view) {
        User user=actor.requireUser();int safeSize=Math.max(1,Math.min(size,100));int safePage=Math.max(0,page);
        if(!Set.of("all","requests","approvals").contains(view)){throw invalid("Consulta de publicações inválida.");}
        if(view.equals("requests")&&user.getRole()!=Role.COORDINATION||view.equals("approvals")&&user.getRole()==Role.MARKETING){throw forbidden();}
        List<Publication> rows=store.list(user.getId(),user.getRole().name(),view,safePage,safeSize);
        // Fetch exactly one page; hasNext is a navigation hint, never a permission decision.
        boolean next=rows.size()>safeSize;
        return new PublicationPage(rows.stream().limit(safeSize).map(p->detail(p,user)).toList(),safePage,safeSize,next);
    }
    @Transactional(readOnly=true)
    public PublicationPage published(int page,int size) {
        User user=requireCoordinator();int safeSize=Math.max(1,Math.min(size,100));int safePage=Math.max(0,page);
        List<Publication> rows=store.publishedForCourses(user.getId(),safePage,safeSize);
        return new PublicationPage(rows.stream().limit(safeSize).map(p->publishedDetail(p,user)).toList(),safePage,safeSize,rows.size()>safeSize);
    }
    @Transactional(readOnly=true)
    public Detail getPublished(UUID id) {User user=requireCoordinator();return publishedDetail(publication(id,false),user);}
    @Transactional(readOnly=true)
    public Detail get(UUID id) {User user=actor.requireUser();Publication p=publication(id,false);checkVisible(p,user);return detail(p,user);}
    @Transactional(readOnly=true)
    public List<TargetView> targets() {
        actor.requireUser();return accounts.findAll().stream().filter(a->a.isActive()&&(a.getCourse()==null||a.getCourse().isActive()))
                .sorted(Comparator.comparing(InstagramAccount::getDisplayName)).map(a->new TargetView(a.getId(),a.getUsername(),a.getDisplayName(),a.getType().name(),a.getCourse()==null?null:a.getCourse().getId())).toList();
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public Detail save(UUID id,SaveRequest request,List<MultipartFile> uploads) {
        DraftContext initial=writes.read(()->validateDraft(id,request,false));
        long initialAccessVersion=initial.user().getAccessVersion();
        Publication previous=initial.previous();
        if (uploads.size()>10) {throw invalid("Use até 10 imagens.");}
        UUID publicationId=previous==null?UUID.randomUUID():id;long revision=previous==null?1:previous.revision()+1;
        List<Media> media=new ArrayList<>();
        List<String> order=request.mediaOrder();
        if (order==null) {order=uploads.isEmpty()&&previous!=null?store.media(id,previous.revision(),false).stream().map(m->"existing:"+m.id()).toList():java.util.stream.IntStream.range(0,uploads.size()).mapToObj(i->"new:"+i).toList();}
        if (order.size()>10||new HashSet<>(order).size()!=order.size()) {throw invalid("Ordem de imagens inválida.");}
        validateMedia(request.format(),order.size(),false);
        for (String selection:order) {
            byte[] data;String contentType;
            try {
                if (selection.startsWith("existing:")&&previous!=null) {
                    Media old=store.media(UUID.fromString(selection.substring(9))).orElseThrow(()->invalid("Mídia não encontrada."));
                    if (!old.publicationId().equals(id)||old.revision()!=previous.revision()) {throw forbidden();}
                    data=old.data();contentType=old.contentType();
                } else if (selection.startsWith("library:")) {
                    Media old=store.media(UUID.fromString(selection.substring(8))).orElseThrow(()->invalid("Mídia não encontrada."));
                    old=readMedia(old.publicationId(),old.id());
                    data=old.data();contentType=old.contentType();
                } else if(selection.startsWith("incoming:")){
                    String[] parts=selection.split(":",-1);if(parts.length!=3)throw invalid("Arquivo recebido inválido.");
                    var shared=incoming.read(UUID.fromString(parts[1]),UUID.fromString(parts[2]));
                    data=shared.data();contentType=shared.contentType();
                } else if (selection.startsWith("new:")) {
                    var upload=uploads.get(Integer.parseInt(selection.substring(4)));
                    if("REEL".equals(request.format())){data=videos.sanitize(upload);contentType="video/mp4";}
                    else{var sanitized=images.sanitizeImage(upload);data=sanitized.data();contentType=sanitized.contentType();}
                }
                else {throw invalid("Mídia inválida.");}
            } catch (IndexOutOfBoundsException|IllegalArgumentException exception) {throw invalid("Mídia inválida.");}
            media.add(new Media(UUID.randomUUID(),publicationId,revision,media.size(),contentType,data,hash(data)));
        }
        validateMedia(request.format(),media.size(),false);
        if(media.stream().anyMatch(m->"REEL".equals(request.format())!=m.contentType().equals("video/mp4"))){
            throw invalid("Reels exige um vídeo. Post, Story e carrossel usam imagens nesta versão.");
        }
        // Adapt before persisting the reviewed version and its approval fingerprint.
        // Existing approved/published bytes are never rewritten by the execution worker.
        if(realPublishing.enabled()) { media=images.prepareForInstagram(request.format(),media); }
        List<Media> prepared=List.copyOf(media);
        return writes.execute(()->persistPrepared(id,publicationId,revision,request,initial.user().getId(),initialAccessVersion,prepared));
    }
    private record DraftContext(User user,Publication previous,UUID source,String origin,List<InstagramAccount> selected) { }
    private DraftContext validateDraft(UUID id,SaveRequest request,boolean lock) {
        User user=actor.requireUser();
        if (user.getRole()==Role.MANAGEMENT) {throw forbidden();}
        Publication previous=id==null?null:publication(id,lock);
        if (previous!=null) {
            checkEdit(previous,user);checkRevision(previous,request.revision());
            if (store.destinations(id).stream().anyMatch(d->d.attemptCount()>0||Set.of("SIMULATED","PUBLISHED","UNKNOWN","SENDING").contains(d.status()))) {
                throw conflict("Esta publicação já tem tentativas. Crie outro rascunho para alterar o conteúdo.");
            }
        }
        UUID source=previous==null?request.sourceCourseId():previous.sourceCourseId();
        String origin=previous==null?user.getRole().name():previous.originRole();
        if (origin.equals("COORDINATION")) {
            if (source==null || (user.getRole()==Role.COORDINATION&&!ownsCourse(user,source))) {throw forbidden();}
            if (!courses.findById(source).map(Course::isActive).orElse(false)) {throw invalid("Curso de origem indisponível.");}
        } else if (source!=null) {throw invalid("Conteúdo do Marketing não exige curso de origem.");}
        List<InstagramAccount> selected=new ArrayList<>();Set<UUID> unique=new HashSet<>();
        for (TargetInput target:request.destinations()) {
            if (!unique.add(target.accountId())) {throw invalid("Escolha cada destino apenas uma vez.");}
            InstagramAccount account=accounts.findById(target.accountId()).orElseThrow(()->invalid("Destino não encontrado."));
            if (!account.isActive()||(account.getCourse()!=null&&!account.getCourse().isActive())) {throw invalid("Um destino está indisponível.");}
            selected.add(account);
        }
        return new DraftContext(user,previous,source,origin,selected);
    }
    private Detail persistPrepared(UUID id,UUID publicationId,long revision,SaveRequest request,UUID userId,long accessVersion,List<Media> media) {
        User locked=users.findLockedById(userId).orElseThrow(()->forbidden());
        if(!locked.hasSystemAccess()||locked.getAccessVersion()!=accessVersion)throw forbidden();
        DraftContext latest=validateDraft(id,request,true);
        User user=latest.user();Publication previous=latest.previous();UUID source=latest.source();String origin=latest.origin();
        List<InstagramAccount> selected=latest.selected();
        if (previous==null) {store.create(publicationId,request.title().strip(),request.format(),request.caption(),user.getId(),origin,source);}
        else {store.revise(id,request.title().strip(),request.format(),request.caption(),revision);}
        storage.requireCapacity(media.stream().mapToLong(m->m.data().length).sum());
        media.forEach(store::addMedia);
        for (int i=0;i<selected.size();i++) {
            InstagramAccount account=selected.get(i);TargetInput input=request.destinations().get(i);
            String caption=input.caption()==null||input.caption().isBlank()?request.caption():input.caption();
            String required=approvalPolicy.required(account.getType().name(),origin,source,account.getCourse()==null?null:account.getCourse().getId(),input.requestApproval());
            String fingerprint=hash((request.format()+"\u0000"+caption+"\u0000"+media.stream().map(Media::digest).collect(Collectors.joining(":"))).getBytes(StandardCharsets.UTF_8));
            store.addDestination(UUID.randomUUID(),publicationId,account.getId(),revision,caption,fingerprint,required);
        }
        log(user.getId(),previous==null?"PUBLICATION_CREATED":"PUBLICATION_REVISED",publicationId,"revision="+revision+";destinations="+selected.size());
        return detail(publication(publicationId,false),user);
    }

    public Detail submit(UUID id,long revision) {
        User user=actor.requireUser();Publication p=publication(id,true);checkEdit(p,user);checkRevision(p,revision);
        validateMedia(p.format(),store.media(id,p.revision(),false).size(),true);
        boolean request=user.getRole()==Role.COORDINATION;
        int changed=request?store.requestPublication(id):store.submit(id,user.getId());
        if(changed==0){throw conflict("Não há rascunhos ou solicitações aguardando encaminhamento.");}
        log(user.getId(),request?"PUBLICATION_REQUESTED":"APPROVALS_REQUESTED",id,"revision="+revision);return detail(p,user);
    }
    public Detail decide(UUID destinationId,DecisionRequest request) {
        User user=actor.requireUser();Destination initial=destination(destinationId);Publication p=publication(initial.publicationId(),true);
        Destination d=destination(destinationId);checkRevision(p,request.revision());
        if (!d.current()||d.revision()!=p.revision()||!canApprove(user,d)||!d.approval().equals("PENDING")
                ||!Set.of("PENDING_APPROVAL","SUSPENDED").contains(d.status())) {throw forbidden();}
        if (!request.approve()&&(request.reason()==null||request.reason().isBlank())) {throw invalid("Informe a justificativa da recusa.");}
        store.decide(d.id(),request.approve(),user.getId(),p.revision(),request.reason()==null?"":request.reason().strip());
        log(user.getId(),request.approve()?"DESTINATION_APPROVED":"DESTINATION_REJECTED",p.id(),"destination="+d.id()+";revision="+p.revision());return detail(p,user);
    }
    public List<UUID> confirm(UUID id,ConfirmRequest request) {
        String mode=request.mode();User user=requirePublisher(mode);Publication p=publication(id,true);checkRevision(p,request.revision());
        if (!"CONFIRMAR".equals(request.confirmation())) {throw invalid("Digite CONFIRMAR para continuar.");}
        validateMedia(p.format(),store.media(id,p.revision(),false).size(),true);
        if (mode.equals("REAL")) {
            if(!realPublishing.allowedFormat(p.format())||request.scheduledAt()!=null&&!realPublishing.schedulingEnabled()){
                throw conflict("Este formato ou o agendamento real ainda não foi habilitado neste ambiente.");
            }
            if (request.failAccounts()!=null&&!request.failAccounts().isEmpty()
                    || request.unknownAccounts()!=null&&!request.unknownAccounts().isEmpty()) {
                throw invalid("O envio real não aceita controles de falha da simulação.");
            }
            List<Media> media=store.media(id,p.revision(),true);
            MediaSanitizer.validateRealPublication(p.format(),media);
        }
        Instant when=request.scheduledAt()==null?Instant.now():request.scheduledAt();
        if (request.scheduledAt()!=null&&when.isBefore(Instant.now())) {throw invalid("Escolha um horário futuro.");}
        List<UUID> scheduled=new ArrayList<>();List<Destination> destinations=store.destinations(id);
        for (Destination d:destinations) {
            boolean state=request.retryFailures()?d.status().equals("FAILED"):Set.of("DRAFT","READY","SUSPENDED").contains(d.status());
            if (!state||!approvalPolicy.valid(d,p)||!d.eligible()) {continue;}
            if (d.attemptCount()>0&&!d.executionMode().equals(mode)) {throw conflict("Uma tentativa não pode mudar entre simulação e envio real. Crie outro rascunho.");}
            if (mode.equals("REAL")) {
                if (!realPublishing.allowedUsername(d.username())) {throw conflict("Um destino não está habilitado para o teste real neste ambiente.");}
                try {com.mkservice.mkoperation.integration.meta.MetaImageRequirements.caption(d.caption());}
                catch (RuntimeException exception) {throw invalid("A legenda deve ter até 2200 caracteres, 30 hashtags e 20 menções.");}
            }
            if (store.unresolved(d.username(),d.fingerprint(),d.id(),mode)) {throw conflict("Há um resultado desconhecido ou envio em andamento para este conteúdo no perfil. Reconcilie a tentativa anterior antes de enviar novamente.");}
            if (store.duplicate(d.username(),d.fingerprint(),d.id(),mode)&&!request.acknowledgeDuplicates()) {throw conflict("Há conteúdo repetido neste perfil. Confirme o alerta de duplicidade.");}
            String outcome=request.unknownAccounts()!=null&&request.unknownAccounts().contains(d.accountId())?"UNKNOWN":request.failAccounts()!=null&&request.failAccounts().contains(d.accountId())?"FAILURE":"SUCCESS";
            store.schedule(d.id(),user.getId(),user.getAccessVersion(),user.getPublishingVersion(),p.revision(),when,request.acknowledgeDuplicates(),outcome,mode);
            store.markScheduledExecution(d.id(),request.scheduledAt()!=null);scheduled.add(d.id());
            log(user.getId(),"DESTINATION_SCHEDULE_CONFIRMED",id,"destination="+d.id()+";revision="+p.revision()+";mode="+mode+";scheduledAt="+when+";previousStatus="+d.status()+";previousScheduledAt="+d.scheduledAt());
        }
        if (scheduled.isEmpty()&&!destinations.stream().allMatch(d->Set.of("SIMULATED","PUBLISHED").contains(d.status()))) {throw conflict("Nenhum destino elegível. Verifique aprovações, suspensão e resultados desconhecidos.");}
        if (!scheduled.isEmpty()) {log(user.getId(),mode.equals("REAL")?"REAL_PUBLICATION_AUTHORIZED":request.scheduledAt()==null?"SIMULATION_CONFIRMED":"SIMULATION_SCHEDULED",id,"revision="+p.revision()+";mode="+mode+";destinations="+scheduled.size());}
        return scheduled;
    }
    public Detail suspend(UUID id) {
        User user=actor.requireUser();if(user.getRole()!=Role.MANAGEMENT&&!user.canPublish()){throw forbidden();}
        Publication p=publication(id,true);store.suspend(id);log(user.getId(),"PUBLICATION_SUSPENDED",id,"revision="+p.revision());return detail(p,user);
    }
    public Detail reconcile(UUID destinationId) {
        User user=actor.requireUser();if(!user.canPublish()){throw forbidden();}
        Destination initial=destination(destinationId);requirePublisher(initial.executionMode());Publication p=publication(initial.publicationId(),true);Destination d=destination(destinationId);
        if(!d.current()||!d.status().equals("UNKNOWN")){throw conflict("Este destino não exige reconciliação.");}
        if(d.executionMode().equals("REAL")) {
            throw conflict("O resultado real precisa de verificação no Instagram. O reenvio continua bloqueado para evitar duplicidade.");
        }
        Optional<UUID> receipt=store.existingReceipt(d.id());
        store.result(d.id(),receipt.isPresent()?"SIMULATED":"FAILED",receipt.orElse(null),"RECONCILIATION","SIMULATION_RECONCILED",receipt.isPresent()?"Simulação reconciliada; não reenviar.":"Simulação não localizada; reenvio permitido após confirmação.",false);
        log(user.getId(),"SIMULATION_RECONCILED",p.id(),"destination="+d.id());return detail(p,user);
    }
    @Transactional(readOnly=true)
    public Media readMedia(UUID id,UUID mediaId) {
        User user=actor.requireUser();Publication p=publication(id,false);checkVisible(p,user);
        Media media=store.media(mediaId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        if(!media.publicationId().equals(id)||media.revision()!=p.revision()){throw forbidden();}return media;
    }
    @Transactional(readOnly=true)
    public List<Problem> problems(UUID destinationId) {
        User user=actor.requireUser();Destination d=destination(destinationId);Publication p=publication(d.publicationId(),false);checkVisible(p,user);
        if(!visibleDestinations(p,user).stream().anyMatch(v->v.id().equals(d.id()))){throw forbidden();}return store.problems(destinationId);
    }
    private Detail detail(Publication p,User user) {return detail(p,user,visibleDestinations(p,user),false);}
    private Detail publishedDetail(Publication p,User user) {
        List<Destination> destinations=store.publishedDestinations(p.id(),user.getId());
        if(destinations.isEmpty()){throw forbidden();}
        return detail(p,user,destinations,true);
    }
    private Detail detail(Publication p,User user,List<Destination> visible,boolean readOnly) {
        List<DestinationView> destinations=visible.stream().map(d->{
            var receipt=d.status().equals("PUBLISHED")?store.realReceipt(d.id()).orElse(null):null;
            var completion=Set.of("SIMULATED","PUBLISHED").contains(d.status())?store.completion(d.id()).orElse(null):null;
            return new DestinationView(d.id(),d.accountId(),d.username(),d.displayName(),d.accountType(),d.courseId(),d.caption(),d.requiredApprover(),d.approval(),d.approvalReason(),d.status(),d.scheduledAt(),d.problem(),d.lastAttemptAt(),d.simulationId(),!readOnly&&canApprove(user,d)&&d.approval().equals("PENDING")&&Set.of("PENDING_APPROVAL","SUSPENDED").contains(d.status()),!readOnly&&(store.duplicate(d.username(),d.fingerprint(),d.id(),"SIMULATION")||store.duplicate(d.username(),d.fingerprint(),d.id(),"REAL")),d.executionMode(),receipt==null?null:receipt.metaMediaId(),receipt==null?null:receipt.permalink(),receipt==null?null:receipt.publishedAt(),completion==null?null:completion.publisherName(),completion==null?null:completion.completedAt());
        }).toList();
        boolean edit=!readOnly&&(user.getRole()==Role.MARKETING||(user.getRole()==Role.COORDINATION&&p.creatorId().equals(user.getId())&&ownsCourse(user,p.sourceCourseId())))&&store.destinations(p.id()).stream().noneMatch(d->d.attemptCount()>0||Set.of("SIMULATED","PUBLISHED","UNKNOWN","SENDING").contains(d.status()));
        boolean submit=!readOnly&&(user.getRole()==Role.MARKETING&&store.destinations(p.id()).stream().anyMatch(d->Set.of("DRAFT","REQUESTED").contains(d.status()))
                ||user.getRole()==Role.COORDINATION&&p.creatorId().equals(user.getId())&&ownsCourse(user,p.sourceCourseId())&&store.destinations(p.id()).stream().anyMatch(d->d.status().equals("DRAFT")));
        return new Detail(p.id(),p.title(),p.format(),p.caption(),p.creatorId(),p.creatorName(),p.originRole(),p.sourceCourseId(),p.revision(),p.createdAt(),store.media(p.id(),p.revision(),false).stream().map(m->new MediaView(m.id(),"/api/publications/"+p.id()+"/media/"+m.id(),m.position(),m.contentType())).toList(),destinations,edit,submit,!readOnly&&(simulation||realPublishing.enabled())&&user.canPublish(),!readOnly&&(user.getRole()==Role.MANAGEMENT||user.canPublish()),simulation,realPublishing.enabled(),realPublishing.storiesEnabled(),realPublishing.carouselsEnabled(),realPublishing.schedulingEnabled(),realPublishing.reelsEnabled());
    }
    private List<Destination> visibleDestinations(Publication p,User user) {
        List<Destination> all=store.destinations(p.id());
        return user.getRole()!=Role.COORDINATION||(p.creatorId().equals(user.getId())&&ownsCourse(user,p.sourceCourseId()))?all:all.stream().filter(d->coordinatorDestinationVisible(user,d)).toList();
    }
    private void checkVisible(Publication p,User user) {
        if(user.getRole()==Role.COORDINATION&&!(p.creatorId().equals(user.getId())&&ownsCourse(user,p.sourceCourseId()))&&visibleDestinations(p,user).isEmpty()){throw forbidden();}
    }
    private void checkEdit(Publication p,User user) {
        if(user.getRole()!=Role.MARKETING&&!(user.getRole()==Role.COORDINATION&&p.creatorId().equals(user.getId()))){throw forbidden();}
        if(user.getRole()==Role.COORDINATION&&!ownsCourse(user,p.sourceCourseId())){throw forbidden();}
    }
    private boolean canApprove(User user,Destination d) {
        return d.requiredApprover().equals("MANAGEMENT")?user.getRole()==Role.MANAGEMENT:
                d.requiredApprover().equals("COORDINATION")&&d.approvalRequestedBy()!=null&&user.getRole()==Role.COORDINATION&&d.courseId()!=null&&ownsCourse(user,d.courseId());
    }
    private boolean coordinatorDestinationVisible(User user,Destination destination) {
        if(destination.courseId()==null||!ownsCourse(user,destination.courseId())){return false;}
        if(destination.requiredApprover().equals("COORDINATION")&&destination.approvalRequestedBy()!=null&&!Set.of("DRAFT","REQUESTED").contains(destination.status())){return true;}
        return destination.status().equals("SIMULATED")&&destination.executionMode().equals("SIMULATION")&&destination.simulationId()!=null
                &&store.existingReceipt(destination.id()).filter(destination.simulationId()::equals).isPresent()
                ||destination.status().equals("PUBLISHED")&&destination.executionMode().equals("REAL")&&store.realReceipt(destination.id()).isPresent();
    }
    private boolean ownsCourse(User user,UUID id) {return id!=null&&links.existsByUserIdAndCourseId(user.getId(),id)&&courses.findById(id).map(Course::isActive).orElse(false);}
    private User requireCoordinator(){User user=actor.requireUser();if(user.getRole()!=Role.COORDINATION){throw forbidden();}return user;}
    private User requirePublisher(String mode){
        User user=actor.requireUser();if(!user.canPublish()){throw forbidden();}
        if(!Set.of("SIMULATION","REAL").contains(mode)){throw invalid("Escolha um modo de envio válido.");}
        if(mode.equals("SIMULATION")&&!simulation){throw conflict("A simulação não está habilitada neste ambiente.");}
        if(mode.equals("REAL")&&!realPublishing.enabled()){throw conflict("A publicação real não está habilitada neste ambiente.");}
        return user;
    }
    private Publication publication(UUID id,boolean lock){return store.publication(id,lock).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Publicação não encontrada."));}
    private Destination destination(UUID id){return store.destination(id,false).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Destino não encontrado."));}
    private void checkRevision(Publication p,Long revision){if(revision==null||revision!=p.revision()){throw conflict("O conteúdo foi alterado. Atualize a publicação.");}}
    public static boolean validApproval(Destination d,long revision){return d.requiredApprover().equals("NONE")&&d.approval().equals("NOT_REQUIRED")||d.approval().equals("APPROVED")&&Objects.equals(d.approvedRevision(),revision);}
    private void validateMedia(String format,int count,boolean required){if(!Set.of("POST","STORY","CAROUSEL","REEL").contains(format)||(required&&count==0)||count>10||(!format.equals("CAROUSEL")&&count>1)||(format.equals("CAROUSEL")&&required&&count<2)){throw invalid("Reel exige um vídeo; Post e Story exigem uma imagem; carrossel exige de 2 a 10 imagens.");}}
    private void log(UUID user,String action,UUID id,String details){audit.save(new AuditLog(user,action,"PUBLICATION",id,details));}
    private static String hash(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(Exception e){throw new IllegalStateException("Digest unavailable");}}
    private static ResponseStatusException invalid(String message){return new ResponseStatusException(HttpStatus.BAD_REQUEST,message);}
    private static ResponseStatusException conflict(String message){return new ResponseStatusException(HttpStatus.CONFLICT,message);}
    private static ResponseStatusException forbidden(){return new ResponseStatusException(HttpStatus.FORBIDDEN,"Operação não autorizada para esta pessoa ou curso.");}
}
