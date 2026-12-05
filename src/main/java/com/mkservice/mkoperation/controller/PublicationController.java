package com.mkservice.mkoperation.controller;

import com.mkservice.mkoperation.dto.PublicationDtos.*;
import com.mkservice.mkoperation.repository.PublicationStore;
import com.mkservice.mkoperation.service.PublicationExecutionDispatcher;
import com.mkservice.mkoperation.service.PublicationWorkflow;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/publications")
public class PublicationController {
    private final PublicationWorkflow workflow;
    private final PublicationExecutionDispatcher executor;
    public PublicationController(PublicationWorkflow workflow,PublicationExecutionDispatcher executor){this.workflow=workflow;this.executor=executor;}
    @GetMapping public PublicationPage list(@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="20")int size,@RequestParam(defaultValue="all")String view){return workflow.list(page,size,view);}
    @GetMapping("/published") public PublicationPage published(@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="20")int size){return workflow.published(page,size);}
    @GetMapping("/published/{id}") public Detail published(@PathVariable UUID id){return workflow.getPublished(id);}
    @GetMapping("/targets") public List<TargetView> targets(){return workflow.targets();}
    @GetMapping("/{id}") public Detail get(@PathVariable UUID id){return workflow.get(id);}
    @PostMapping(consumes=MediaType.MULTIPART_FORM_DATA_VALUE) @ResponseStatus(HttpStatus.CREATED)
    public Detail create(@Valid @RequestPart("data") SaveRequest data,@RequestPart(value="files",required=false)List<MultipartFile> files){return workflow.save(null,data,files==null?List.of():files);}
    @PutMapping(value="/{id}",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public Detail update(@PathVariable UUID id,@Valid @RequestPart("data")SaveRequest data,@RequestPart(value="files",required=false)List<MultipartFile> files){return workflow.save(id,data,files==null?List.of():files);}
    @PostMapping("/{id}/submit") public Detail submit(@PathVariable UUID id,@Valid @RequestBody RevisionRequest request){return workflow.submit(id,request.revision());}
    @PostMapping("/destinations/{id}/decision") public Detail decide(@PathVariable UUID id,@Valid @RequestBody DecisionRequest request){return workflow.decide(id,request);}
    @PostMapping("/{id}/confirm") public Detail confirm(@PathVariable UUID id,@Valid @RequestBody ConfirmRequest request){
        var ids=workflow.confirm(id,request);if(request.scheduledAt()==null){ids.forEach(executor::execute);}return workflow.get(id);
    }
    @PostMapping("/{id}/suspend") public Detail suspend(@PathVariable UUID id){return workflow.suspend(id);}
    @PostMapping("/destinations/{id}/reconcile") public Detail reconcile(@PathVariable UUID id){return workflow.reconcile(id);}
    @GetMapping("/destinations/{id}/problems") public List<PublicationStore.Problem> problems(@PathVariable UUID id){return workflow.problems(id);}
    @GetMapping("/{id}/media/{mediaId}") public ResponseEntity<org.springframework.core.io.Resource> media(@PathVariable UUID id,@PathVariable UUID mediaId){
        var media=workflow.readMedia(id,mediaId);return ResponseEntity.ok().contentType(MediaType.parseMediaType(media.contentType()))
                .cacheControl(CacheControl.noStore()).header("X-Content-Type-Options","nosniff").body(new org.springframework.core.io.ByteArrayResource(media.data()));
    }
}
