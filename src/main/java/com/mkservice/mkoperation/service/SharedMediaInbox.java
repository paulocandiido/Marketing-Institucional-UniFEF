package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.domain.*;
import com.mkservice.mkoperation.repository.*;
import com.mkservice.mkoperation.security.CurrentActor;
import jakarta.persistence.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.zip.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

/** Owner-bound temporary files, never destinations, publications, credentials or Meta calls. */
@Service
public class SharedMediaInbox {
    private static final long BUDGET=256L*1024*1024,MAX_ARCHIVE=130L*1024*1024;
    private final Path root;
    private final CurrentActor actor;
    private final UserRepository users;
    private final AuditLogRepository audit;
    private final MediaSanitizer images;
    private final VideoSanitizer videos;
    private final WriteTransaction writes;
    private final JsonMapper json=JsonMapper.builder().build();
    private final Semaphore preparation=new Semaphore(1);
    @PersistenceContext private EntityManager entityManager;
    public record Item(UUID id,int position,String contentType,int size,String digest) { }
    public record Stored(UUID id,UUID owner,long accessVersion,long expiresAt,String title,String text,String format,List<Item> media) { }
    public record Media(UUID id,int position,String contentType,String url) { }
    public record View(UUID id,String title,String text,String format,String expiresAt,List<Media> media) { }
    public record Content(byte[] data,String contentType) { }
    private record Prepared(Item item,byte[] data) { }
    public SharedMediaInbox(CurrentActor actor,UserRepository users,AuditLogRepository audit,MediaSanitizer images,VideoSanitizer videos,
            @Value("${mkoperation.shared-media.directory:.local/shared-media}")String directory,WriteTransaction writes){
        this.actor=actor;this.users=users;this.audit=audit;this.images=images;this.videos=videos;this.writes=writes;
        root=Path.of(directory).toAbsolutePath().normalize();
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public View receive(List<MultipartFile> files,String title,String text){
        User owner=marketing();long accessVersion=owner.getAccessVersion();
        if(files==null||files.isEmpty()||files.size()>10)throw invalid("Compartilhe um vídeo ou até dez imagens.");
        if(!preparation.tryAcquire())throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Um arquivo está sendo preparado. Aguarde e tente novamente.");
        try{
            checkCapacity(owner.getId(),0);
            var prepared=new ArrayList<Prepared>();boolean video=false;
            for(var file:files){
                if(file.isEmpty())throw invalid("O compartilhamento chegou sem arquivo. Compartilhe novamente ou selecione o arquivo no celular.");
                byte[] header;try(var input=file.getInputStream()){header=input.readNBytes(16);}
                boolean image=header.length>=3&&((header[0]&255)==255&&(header[1]&255)==216
                        ||header.length>=8&&HexFormat.of().formatHex(header,0,8).equals("89504e470d0a1a0a"));
                byte[] data;String type;
                if(image){var clean=images.sanitizeImage(file);data=clean.data();type=clean.contentType();}
                else{
                    if(files.size()!=1)throw invalid("Compartilhe apenas um vídeo por vez, separado das imagens.");
                    data=videos.sanitize(file);type="video/mp4";video=true;
                }
                prepared.add(new Prepared(new Item(UUID.randomUUID(),prepared.size(),type,data.length,digest(data)),data));
            }
            boolean preparedVideo=video;
            return writes.execute(()->persistReceived(owner.getId(),accessVersion,title,text,preparedVideo,prepared));
        }catch(ResponseStatusException exception){throw exception;}
        catch(Exception exception){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Não foi possível receber o arquivo. Tente novamente pela Central.");}
        finally{preparation.release();}
    }
    private View persistReceived(UUID ownerId,long accessVersion,String title,String text,boolean video,List<Prepared> prepared){
        try{
            User current=users.findLockedById(ownerId).orElseThrow(SharedMediaInbox::missing);
            entityManager.refresh(current,LockModeType.PESSIMISTIC_WRITE);
            if(!current.hasSystemAccess()||current.getRole()!=Role.MARKETING||current.getAccessVersion()!=accessVersion)throw missing();
            var stored=new Stored(UUID.randomUUID(),current.getId(),accessVersion,Instant.now().plusSeconds(900).toEpochMilli(),
                    cleanText(title,150,video?"Vídeo recebido":"Imagens recebidas"),cleanText(text,5000,""),
                    video?"REEL":prepared.size()>1?"CAROUSEL":"POST",prepared.stream().map(Prepared::item).toList());
            write(stored,prepared);
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization(){
                        @Override public void afterCompletion(int status){
                            if(status!=STATUS_COMMITTED)try{Files.deleteIfExists(archive(stored.id()));}catch(Exception ignored){/* Expiry also denies access and bounds later cleanup. */}
                        }
                    });
            audit.save(new AuditLog(current.getId(),"SHARED_MEDIA_RECEIVED","SHARED_MEDIA",stored.id(),"items="+prepared.size()));
            return view(stored);
        }catch(ResponseStatusException exception){throw exception;}
        catch(Exception exception){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Não foi possível receber o arquivo. Tente novamente pela Central.");}
    }
    @Transactional(readOnly=true) public View inspect(UUID id){return view(owned(id,marketing()));}
    @Transactional(readOnly=true) public synchronized List<View> list(){
        User owner=marketing();var result=new ArrayList<View>();if(!Files.exists(root))return result;
        try{requireDirectory();cleanup();for(Path file:archives()){
            Stored item=metadata(file);if(item.owner().equals(owner.getId())&&item.accessVersion()==owner.getAccessVersion())result.add(view(item));
        }}catch(Exception exception){throw missing();}return result;
    }
    @Transactional(readOnly=true) public Content read(UUID id,UUID mediaId){
        Stored stored=owned(id,marketing());Item item=stored.media().stream().filter(m->m.id().equals(mediaId)).findFirst().orElseThrow(SharedMediaInbox::missing);
        try(var zip=new ZipFile(archive(id).toFile())){
            var entry=zip.getEntry(mediaId+".bin");if(entry==null||item.size()<1||item.size()>VideoSanitizer.MAX_PREPARED_BYTES||entry.getSize()!=item.size())throw missing();
            byte[] data;try(var input=zip.getInputStream(entry)){data=input.readNBytes(item.size()+1);}
            if(data.length!=item.size()||!digest(data).equals(item.digest()))throw missing();return new Content(data,item.contentType());
        }catch(Exception exception){throw missing();}
    }
    @Transactional public synchronized void discard(UUID id){
        User owner=marketing();owned(id,owner);try{Files.deleteIfExists(archive(id));}catch(Exception exception){throw missing();}
        audit.save(new AuditLog(owner.getId(),"SHARED_MEDIA_DISCARDED","SHARED_MEDIA",id,"temporary=true"));
    }
    private User marketing(){User user=actor.requireUser();if(user.getRole()!=Role.MARKETING)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"O recebimento pelo celular pertence ao Marketing.");return user;}
    private synchronized Stored owned(UUID id,User user){
        try{requireDirectory();Stored item=metadata(archive(id));
            if(item.expiresAt()<=System.currentTimeMillis()){Files.deleteIfExists(archive(id));throw missing();}
            if(!item.id().equals(id)||!item.owner().equals(user.getId())||item.accessVersion()!=user.getAccessVersion())throw missing();return item;
        }catch(Exception exception){throw missing();}
    }
    private synchronized void write(Stored stored,List<Prepared> media)throws Exception{
        long added=media.stream().mapToLong(m->m.data().length).sum()+32768;
        checkCapacity(stored.owner(),added);
        Path temporary=Files.createTempFile(root,"pending-",".tmp");
        try{
            try(var zip=new ZipOutputStream(Files.newOutputStream(temporary))){
                zip.setLevel(0);zip.putNextEntry(new ZipEntry("bundle.json"));zip.write(json.writeValueAsBytes(stored));zip.closeEntry();
                for(var item:media){zip.putNextEntry(new ZipEntry(item.item().id()+".bin"));zip.write(item.data());zip.closeEntry();}
            }
            if(Files.size(temporary)>MAX_ARCHIVE)throw invalid("Os arquivos excedem o limite de recebimento.");
            privatePermissions(temporary,false);Files.move(temporary,archive(stored.id()),StandardCopyOption.ATOMIC_MOVE);
        }finally{Files.deleteIfExists(temporary);}
    }
    private synchronized void checkCapacity(UUID owner,long added)throws Exception{
        prepareDirectory();cleanup();var existing=archives();long used=0;int owned=0;
        for(Path file:existing){used+=Files.size(file);if(metadata(file).owner().equals(owner))owned++;}
        if(existing.size()>=64||owned>=3||used+added>BUDGET||Files.getFileStore(root).getUsableSpace()<added+64L*1024*1024)
            throw new ResponseStatusException(HttpStatus.INSUFFICIENT_STORAGE,"Há arquivos recebidos aguardando revisão ou pouco espaço disponível. Use ou descarte os anteriores antes de compartilhar outros.");
    }
    private void prepareDirectory()throws Exception{
        if(Files.isSymbolicLink(root))throw missing();Files.createDirectories(root);privatePermissions(root,true);requireDirectory();
    }
    private void requireDirectory(){if(!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(root))throw missing();}
    private List<Path> archives()throws Exception{
        var files=new ArrayList<Path>();try(var stream=Files.newDirectoryStream(root,"*.zip")){
            for(Path file:stream)if(file.getFileName().toString().matches("[a-f0-9-]{36}\\.zip")&&Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)&&!Files.isSymbolicLink(file))files.add(file);
        }return files;
    }
    private void cleanup()throws Exception{
        for(Path file:archives()){
            try{if(metadata(file).expiresAt()<=System.currentTimeMillis())Files.deleteIfExists(file);}catch(Exception invalid){Files.deleteIfExists(file);}
        }
        try(var stream=Files.newDirectoryStream(root,"pending-*.tmp")){
            for(Path file:stream)if(!Files.isSymbolicLink(file)&&Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)
                    &&Files.getLastModifiedTime(file).toMillis()<System.currentTimeMillis()-900000)Files.deleteIfExists(file);
        }
    }
    private Stored metadata(Path path)throws Exception{
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(path)||Files.size(path)>MAX_ARCHIVE)throw missing();
        try(var zip=new ZipFile(path.toFile())){
            var entry=zip.getEntry("bundle.json");if(entry==null)throw missing();
            byte[] data;try(var input=zip.getInputStream(entry)){data=input.readNBytes(32769);}if(data.length>32768)throw missing();
            Stored item=json.readValue(data,Stored.class);
            if(item.id()==null||item.owner()==null||item.media()==null||item.media().isEmpty()||item.media().size()>10
                    ||!List.of("POST","CAROUSEL","REEL").contains(item.format())||item.media().stream().anyMatch(m->m.id()==null||!List.of("image/png","image/jpeg","video/mp4").contains(m.contentType())))throw missing();return item;
        }
    }
    private Path archive(UUID id){return root.resolve(id+".zip");}
    private static void privatePermissions(Path path,boolean directory)throws Exception{
        if(Files.getFileStore(path).supportsFileAttributeView("posix"))Files.setPosixFilePermissions(path,PosixFilePermissions.fromString(directory?"rwx------":"rw-------"));
    }
    private static String cleanText(String value,int limit,String fallback){String result=value==null?"":value.strip();if(result.length()>limit)result=result.substring(0,limit);return result.isBlank()?fallback:result;}
    private static String digest(byte[] data)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));}
    private View view(Stored stored){return new View(stored.id(),stored.title(),stored.text(),stored.format(),Instant.ofEpochMilli(stored.expiresAt()).toString(),stored.media().stream().map(m->new Media(m.id(),m.position(),m.contentType(),"/api/incoming-media/"+stored.id()+"/media/"+m.id())).toList());}
    private static ResponseStatusException missing(){return new ResponseStatusException(HttpStatus.NOT_FOUND,"O arquivo recebido não está disponível. Compartilhe novamente.");}
    private static ResponseStatusException invalid(String message){return new ResponseStatusException(HttpStatus.BAD_REQUEST,message);}
}
