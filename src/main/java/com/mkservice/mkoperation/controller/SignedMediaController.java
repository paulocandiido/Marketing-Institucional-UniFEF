package com.mkservice.mkoperation.controller;

import com.mkservice.mkoperation.service.SignedMediaService;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class SignedMediaController {
    private final SignedMediaService media;
    public SignedMediaController(SignedMediaService media) { this.media = media; }
    @GetMapping("/api/meta/media/{destinationId}/{mediaId}")
    public ResponseEntity<org.springframework.core.io.Resource> get(@PathVariable UUID destinationId, @PathVariable UUID mediaId,
            @RequestParam UUID attempt, @RequestParam long expires, @RequestParam String signature,jakarta.servlet.http.HttpServletRequest request) {
        var file=media.readMedia(destinationId,mediaId,attempt,expires,signature);
        var response=ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(file.contentType())).contentLength(file.data().length)
                .header("X-Content-Type-Options", "nosniff").header("Referrer-Policy", "no-referrer");
        return "HEAD".equals(request.getMethod())?response.build():response.body(new org.springframework.core.io.ByteArrayResource(file.data()));
    }
}
