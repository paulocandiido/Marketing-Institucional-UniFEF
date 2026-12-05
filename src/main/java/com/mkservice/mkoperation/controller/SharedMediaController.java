package com.mkservice.mkoperation.controller;

import com.mkservice.mkoperation.service.SharedMediaInbox;
import java.util.List;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/incoming-media")
public class SharedMediaController {
    private final SharedMediaInbox inbox;
    public SharedMediaController(SharedMediaInbox inbox){this.inbox=inbox;}
    @PostMapping(consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public SharedMediaInbox.View receive(@RequestParam("files")List<MultipartFile> files,
            @RequestParam(required=false)String title,@RequestParam(required=false)String text){return inbox.receive(files,title,text);}
    @GetMapping public List<SharedMediaInbox.View> list(){return inbox.list();}
    @GetMapping("/{id}") public SharedMediaInbox.View inspect(@PathVariable UUID id){return inbox.inspect(id);}
    @DeleteMapping("/{id}") public ResponseEntity<Void> discard(@PathVariable UUID id){inbox.discard(id);return ResponseEntity.noContent().build();}
    @GetMapping("/{id}/media/{mediaId}")
    public ResponseEntity<org.springframework.core.io.Resource> media(@PathVariable UUID id,@PathVariable UUID mediaId){
        var content=inbox.read(id,mediaId);return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options","nosniff").contentType(MediaType.parseMediaType(content.contentType()))
                .body(new org.springframework.core.io.ByteArrayResource(content.data()));
    }
}
