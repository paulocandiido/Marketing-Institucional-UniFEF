package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.integration.meta.MetaSettings;
import com.mkservice.mkoperation.repository.PublicationStore;
import com.mkservice.mkoperation.repository.RealPublicationStore;
import com.mkservice.mkoperation.repository.UserRepository;
import com.mkservice.mkoperation.repository.MetaConnectionStore;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Short-lived capability for Meta to fetch the exact approved JPEG, never a public media directory. */
@Service
public class SignedMediaService {
    private final RealPublishingSettings real;
    private final MetaSettings meta;
    private final PublicationStore publications;
    private final RealPublicationStore attempts;
    private final UserRepository users;
    private final MetaConnectionStore connections;
    private final PublicationApprovalPolicy approvalPolicy;
    public SignedMediaService(RealPublishingSettings real, MetaSettings meta, PublicationStore publications,
            RealPublicationStore attempts, UserRepository users, MetaConnectionStore connections,PublicationApprovalPolicy approvalPolicy) {
        this.real = real; this.meta = meta; this.publications = publications; this.attempts = attempts; this.users = users;
        this.connections=connections;
        this.approvalPolicy=approvalPolicy;
    }
    public String url(UUID destinationId, UUID mediaId, UUID attemptKey) {
        long expires = Instant.now().plusSeconds(900).getEpochSecond();
        String signature = Base64.getUrlEncoder().withoutPadding().encodeToString(mac(destinationId, mediaId, attemptKey, expires));
        return real.publicBaseUri().resolve("/api/meta/media/" + destinationId + "/" + mediaId)
                + "?attempt=" + attemptKey + "&expires=" + expires + "&signature=" + signature;
    }
    @Transactional(readOnly = true)
    public byte[] read(UUID destinationId, UUID mediaId, UUID key, long expires, String signature) {
        return readMedia(destinationId,mediaId,key,expires,signature).data();
    }
    @Transactional(readOnly = true)
    public PublicationStore.Media readMedia(UUID destinationId, UUID mediaId, UUID key, long expires, String signature) {
        long now = Instant.now().getEpochSecond();
        if (!real.enabled() || expires <= now || expires > now + 901 || signature == null || !signature.matches("[A-Za-z0-9_-]{43}")) { throw hidden(); }
        byte[] supplied;
        try { supplied = Base64.getUrlDecoder().decode(signature); } catch (IllegalArgumentException exception) { throw hidden(); }
        if (!MessageDigest.isEqual(mac(destinationId, mediaId, key, expires), supplied)) { throw hidden(); }
        var attempt = attempts.find(destinationId, false).filter(a -> a.key().equals(key)
                && Set.of("CLAIMED", "PREPARING", "ASSEMBLING", "READY", "PUBLISHING", "UNKNOWN").contains(a.state())).orElseThrow(SignedMediaService::hidden);
        var destination = publications.destination(destinationId, false).orElseThrow(SignedMediaService::hidden);
        var publication = publications.publication(destination.publicationId(), false).orElseThrow(SignedMediaService::hidden);
        if(destination.confirmedBy()==null){throw hidden();}
        var publisher = users.findById(destination.confirmedBy()).orElseThrow(SignedMediaService::hidden);
        var connection=connections.find(destination.accountId(),false).orElseThrow(SignedMediaService::hidden);
        if (!destination.current() || !destination.eligible() || !"REAL".equals(destination.executionMode())
                || !Set.of("SENDING", "UNKNOWN").contains(destination.status()) || !real.allowedUsername(destination.username()) || !real.allowedFormat(publication.format())
                || publications.scheduledExecution(destinationId)&&!real.schedulingEnabled()
                || !publisher.isActive() || !publisher.canPublish()
                || !Long.valueOf(publisher.getAccessVersion()).equals(destination.confirmedAccessVersion())
                || !Long.valueOf(publisher.getPublishingVersion()).equals(destination.confirmedPublishingVersion())
                || !Long.valueOf(publication.revision()).equals(destination.confirmedRevision())
                || connection.revision()!=attempt.connectionRevision() || !connection.instagramUserId().equals(attempt.instagramUserId())
                || !connection.status(true,destination.username(),true).equals("CONNECTED")
                || destination.revision() != publication.revision() || !approvalPolicy.valid(destination, publication)) { throw hidden(); }
        var media = publications.media(mediaId).filter(m -> m.publicationId().equals(publication.id())
                && m.revision() == publication.revision() && ("REEL".equals(publication.format())?"video/mp4":"image/jpeg").equals(m.contentType())).orElseThrow(SignedMediaService::hidden);
        return media;
    }
    private byte[] mac(UUID destinationId, UUID mediaId, UUID key, long expires) {
        byte[] master = meta.tokenKey();
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(master, "HmacSHA256"));
            return mac.doFinal(("mkoperation:media:v1:" + destinationId + ":" + mediaId + ":" + key + ":" + expires).getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException exception) { throw new IllegalStateException("Não foi possível assinar a mídia."); }
        finally { java.util.Arrays.fill(master, (byte) 0); }
    }
    private static ResponseStatusException hidden() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Mídia indisponível."); }
}
