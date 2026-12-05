package com.mkservice.mkoperation.controller;

import com.mkservice.mkoperation.service.PublicationWorkspaceService;
import com.mkservice.mkoperation.dto.PublicationDtos.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/workspace")
public class PublicationWorkspaceController {
    private final PublicationWorkspaceService service;
    public PublicationWorkspaceController(PublicationWorkspaceService service){this.service=service;}
    @GetMapping("/publications")
    public PublicationPage query(@RequestParam(defaultValue="all") String view,@RequestParam(defaultValue="") String q,
            @RequestParam(defaultValue="") String profile,@RequestParam(defaultValue="") String person,@RequestParam(defaultValue="") String status,
            @RequestParam(defaultValue="") String format,@RequestParam(required=false) LocalDate from,@RequestParam(required=false) LocalDate to,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){
        return service.query(new PublicationWorkspaceService.Query(view,q,profile,person,status,format,from,to,page,size));
    }
    @GetMapping("/media") public PublicationWorkspaceService.MediaPage media(@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return service.library(q,page,size);}
    @PostMapping("/publications/{id}/duplicate") public Detail duplicate(@PathVariable UUID id,@Valid @RequestBody RevisionRequest request){return service.duplicate(id,request.revision());}
    public record CommentRequest(@Positive long revision,@NotBlank @Size(max=1000) String message) { }
    @GetMapping("/destinations/{id}/comments") public java.util.List<PublicationWorkspaceService.Comment> comments(@PathVariable UUID id,@RequestParam(defaultValue="0")int page){return service.comments(id,page);}
    @PostMapping("/destinations/{id}/comments") @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void comment(@PathVariable UUID id,@Valid @RequestBody CommentRequest request){service.comment(id,request.revision(),request.message());}
}
