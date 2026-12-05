package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.domain.AuditLog;
import com.mkservice.mkoperation.domain.InstagramAccount;
import com.mkservice.mkoperation.domain.Role;
import com.mkservice.mkoperation.domain.User;
import com.mkservice.mkoperation.dto.InstagramConnectionDtos.AuthorizationResponse;
import com.mkservice.mkoperation.dto.InstagramConnectionDtos.ConnectionResponse;
import com.mkservice.mkoperation.integration.meta.MetaGateway;
import com.mkservice.mkoperation.integration.meta.CourseInstagramCatalog;
import com.mkservice.mkoperation.integration.meta.MetaGatewayException;
import com.mkservice.mkoperation.integration.meta.MetaSettings;
import com.mkservice.mkoperation.integration.meta.MetaTokenVault;
import com.mkservice.mkoperation.repository.AuditLogRepository;
import com.mkservice.mkoperation.repository.InstagramAccountRepository;
import com.mkservice.mkoperation.repository.MetaConnectionStore;
import com.mkservice.mkoperation.repository.UserRepository;
import com.mkservice.mkoperation.security.CurrentActor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Connection only: this service cannot publish, schedule, or return a token to a browser. */
@Service
public class InstagramConnectionService {
    private final CurrentActor currentActor;
    private final UserRepository users;
    private final InstagramAccountRepository accounts;
    private final InstagramAccountService registry;
    private final MetaConnectionStore store;
    private final MetaSettings settings;
    private final RealPublishingSettings realPublishing;
    private final MetaGateway gateway;
    private final MetaTokenVault vault;
    private final AuditLogRepository audit;
    private final TransactionTemplate transaction;
    private final SecureRandom random = new SecureRandom();
    @PersistenceContext private EntityManager entityManager;

    public InstagramConnectionService(CurrentActor currentActor, UserRepository users, InstagramAccountRepository accounts,
            InstagramAccountService registry, MetaConnectionStore store, MetaSettings settings, MetaGateway gateway,
            MetaTokenVault vault, AuditLogRepository audit, PlatformTransactionManager manager,
            RealPublishingSettings realPublishing) {
        this.currentActor = currentActor;
        this.users = users;
        this.accounts = accounts;
        this.registry = registry;
        this.store = store;
        this.settings = settings;
        this.realPublishing = realPublishing;
        this.gateway = gateway;
        this.vault = vault;
        this.audit = audit;
        transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public ConnectionResponse get(UUID accountId) {
        return inTransaction(() -> {
            var visible = registry.get(accountId); // Includes the existing coordinator/course scope check.
            var connection = store.find(accountId, false).orElse(null);
            if (connection == null) { return new ConnectionResponse("NOT_CONNECTED", null, null, null, null, false); }
            String status = visible.connectionStatus();
            return new ConnectionResponse(status, connection.instagramUserId(), connection.username(), connection.expiresAt(),
                    connection.lastVerifiedAt(), status.equals("CONNECTED")
                    && !connection.issuedAt().plus(Duration.ofHours(24)).isAfter(Instant.now()));
        });
    }

    public AuthorizationResponse authorize(UUID accountId, long version, HttpServletRequest request) {
        currentActor.requireManagement();
        requireEnabled();
        requireOrigin(request);
        return inTransaction(() -> {
            User actor = lockActor(null);
            InstagramAccount account = lockAccount(accountId);
            if (account.getVersion() != version) { throw conflict("O perfil foi alterado. Atualize a página antes de conectar."); }
            byte[] stateBytes = new byte[32];
            random.nextBytes(stateBytes);
            String state = Base64.getUrlEncoder().withoutPadding().encodeToString(stateBytes);
            Instant expiresAt = Instant.now().plus(Duration.ofMinutes(5));
            store.createState(hash(state), hash(request.getSession().getId()), actor.getId(), actor.getAccessVersion(),
                    accountId, account.getVersion(), account.getUsername(), expiresAt);
            record(actor, accountId, "INSTAGRAM_AUTHORIZATION_STARTED");
            return new AuthorizationResponse(settings.authorizationUri(state).toString(), expiresAt);
        });
    }

    public String callback(String state, String code, String error, HttpServletRequest request) {
        // A callback is never a credential import endpoint. State and the original active session are mandatory.
        User actor = currentActor.requireManagement();
        UUID attemptedAccountId = null;
        try {
            requireEnabled();
            requireOrigin(request);
            if (state == null || !state.matches("[A-Za-z0-9_-]{43,128}") || request.getSession(false) == null) { return "failed"; }
            MetaConnectionStore.State pending = inTransaction(() -> store.consumeState(hash(state),
                    hash(request.getSession(false).getId()), actor.getId(), actor.getAccessVersion()).orElse(null));
            if (pending == null) { return "failed"; }
            attemptedAccountId = pending.accountId();
            // Consumption commits before contacting Meta, even if authorization is cancelled or the exchange fails.
            if (error != null) {
                recordOutcome(actor.getId(), pending.accountId(), error.equals("access_denied")
                        ? "INSTAGRAM_AUTHORIZATION_CANCELLED" : "INSTAGRAM_AUTHORIZATION_FAILED");
                return error.equals("access_denied") ? "cancelled" : "failed";
            }
            if (code == null || code.isBlank() || code.length() > 4096 || code.codePoints().anyMatch(Character::isISOControl)) {
                recordOutcome(actor.getId(), pending.accountId(), "INSTAGRAM_AUTHORIZATION_FAILED");
                return "failed";
            }
            inTransaction(() -> {
                lockActor(pending.accessVersion());
                checkPendingAccount(pending);
                return null;
            });
            MetaGateway.Grant grant = gateway.exchangeCode(code);
            validateGrant(grant, true);
            MetaGateway.Identity identity = gateway.identity(grant.accessToken());
            validateIdentity(identity, pending.username());
            byte[] encrypted = vault.encrypt(pending.accountId(), identity.userId(), grant.accessToken());
            inTransaction(() -> {
                User current = lockActor(pending.accessVersion());
                InstagramAccount account = checkPendingAccount(pending);
                store.save(account.getId(), identity.userId(), account.getUsername(), encrypted, grant.issuedAt(),
                        grant.expiresAt(), MetaSettings.requiredScopes(), current.getId(), Instant.now());
                record(current, account.getId(), "INSTAGRAM_CONNECTED");
                return null;
            });
            return "connected";
        } catch (RuntimeException exception) {
            // Do not put upstream bodies, URLs, codes, secrets, or arbitrary error parameters into a redirect/log.
            if (attemptedAccountId != null) { recordOutcome(actor.getId(), attemptedAccountId, "INSTAGRAM_AUTHORIZATION_FAILED"); }
            return "failed";
        }
    }

    public ConnectionResponse refresh(UUID accountId) {
        currentActor.requireManagement();
        requireEnabled();
        RefreshSnapshot snapshot = inTransaction(() -> {
            User actor = lockActor(null);
            InstagramAccount account = lockAccount(accountId);
            var connection = store.find(accountId, true).orElseThrow(() -> conflict("Conecte o perfil antes de renovar."));
            if (!connection.status(true, account.getUsername(), true).equals("CONNECTED")) {
                throw conflict("A conexão precisa de nova autorização no Instagram.");
            }
            if (connection.issuedAt().plus(Duration.ofHours(24)).isAfter(Instant.now())) {
                throw conflict("A autorização só pode ser renovada após 24 horas de sua emissão.");
            }
            return new RefreshSnapshot(actor.getAccessVersion(), account.getVersion(), connection);
        });
        try {
            var previous = snapshot.connection();
            MetaGateway.Grant grant = gateway.refresh(vault.decrypt(accountId, previous.instagramUserId(), previous.ciphertext()));
            validateGrant(grant, false);
            MetaGateway.Identity identity = gateway.identity(grant.accessToken());
            validateIdentity(identity, previous.username());
            if (!identity.userId().equals(previous.instagramUserId())) { throw new MetaGatewayException(MetaGatewayException.Reason.AUTHORIZATION); }
            byte[] encrypted = vault.encrypt(accountId, identity.userId(), grant.accessToken());
            inTransaction(() -> {
                User actor = lockActor(snapshot.accessVersion());
                InstagramAccount account = lockAccount(accountId);
                var current = store.find(accountId, true).orElseThrow(() -> conflict("A conexão foi removida."));
                if (account.getVersion() != snapshot.accountVersion() || current.revision() != previous.revision()) {
                    throw conflict("O perfil ou a conexão foi alterado. Atualize a página.");
                }
                store.save(accountId, identity.userId(), account.getUsername(), encrypted, grant.issuedAt(), grant.expiresAt(),
                        previous.scopes(), actor.getId(), Instant.now());
                record(actor, accountId, "INSTAGRAM_AUTHORIZATION_REFRESHED");
                return null;
            });
            return get(accountId);
        } catch (MetaGatewayException exception) {
            if (exception.reason() == MetaGatewayException.Reason.AUTHORIZATION) {
                inTransaction(() -> {
                    User actor = lockActor(snapshot.accessVersion());
                    InstagramAccount account = lockAccount(accountId);
                    if (account.getVersion() == snapshot.accountVersion()
                            && store.requireReauthorization(accountId, snapshot.connection().revision())) {
                        record(actor, accountId, "INSTAGRAM_REAUTHORIZATION_REQUIRED");
                    }
                    return null;
                });
            }
            throw new ResponseStatusException(exception.reason() == MetaGatewayException.Reason.AUTHORIZATION
                    ? HttpStatus.CONFLICT : HttpStatus.BAD_GATEWAY, exception.getMessage());
        } catch (IllegalStateException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Não foi possível acessar a autorização. Confira a configuração segura do servidor.");
        }
    }

    public void disconnect(UUID accountId) {
        inTransaction(() -> {
            User actor = lockActor(null);
            InstagramAccount account = accounts.findLockedById(accountId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Perfil não encontrado."));
            // A consumed state may already be exchanging a code outside a transaction.
            // Advancing the durable profile version also cancels that in-flight exchange and old refresh snapshots.
            entityManager.lock(account, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
            store.invalidate(accountId);
            record(actor, accountId, "INSTAGRAM_DISCONNECTED");
            return null;
        });
    }

    private User lockActor(Long expectedAccessVersion) {
        User observed = currentActor.requireManagement();
        long observedAccessVersion = observed.getAccessVersion();
        User actor = users.findLockedById(observed.getId()).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        // Re-read after waiting for the row lock: the persistence context may contain the earlier access check.
        entityManager.refresh(actor, LockModeType.PESSIMISTIC_WRITE);
        if (!actor.isActive() || actor.getRole() != Role.MANAGEMENT || actor.getAccessVersion() != observedAccessVersion
                || expectedAccessVersion != null && actor.getAccessVersion() != expectedAccessVersion) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Acesso revogado.");
        }
        return actor;
    }

    private InstagramAccount lockAccount(UUID accountId) {
        InstagramAccount account = accounts.findLockedById(accountId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Perfil não encontrado."));
        if (!account.isActive() || account.getCourse() != null && !account.getCourse().isActive()) {
            throw conflict("O cadastro e o curso precisam estar ativos para conectar.");
        }
        // Rechecked both before the external exchange/refresh and before persisting its result.
        if (realPublishing.connectionScopeRestricted() && !realPublishing.allowedUsername(account.getUsername())
                && !(account.getCourse() != null && CourseInstagramCatalog.matches(account.getUsername(), account.getCourse().getName()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "O perfil não está autorizado para conexão neste curso ou instituição.");
        }
        return account;
    }

    private InstagramAccount checkPendingAccount(MetaConnectionStore.State pending) {
        InstagramAccount account = lockAccount(pending.accountId());
        if (account.getVersion() != pending.accountVersion() || !account.getUsername().equals(pending.username())) {
            throw conflict("O perfil mudou durante a autorização. Inicie novamente.");
        }
        return account;
    }

    private static void validateGrant(MetaGateway.Grant grant, boolean requireScopes) {
        Instant now = Instant.now();
        if (grant == null || grant.accessToken() == null || grant.accessToken().isBlank()
                || grant.issuedAt() == null || grant.expiresAt() == null || !grant.expiresAt().isAfter(now)
                || !grant.expiresAt().isAfter(grant.issuedAt()) || grant.issuedAt().isAfter(now.plusSeconds(60))) {
            throw new MetaGatewayException(MetaGatewayException.Reason.INVALID_RESPONSE);
        }
        if ((requireScopes || !grant.scopes().isEmpty()) && !grant.scopes().containsAll(MetaSettings.requiredScopes())) {
            throw new MetaGatewayException(MetaGatewayException.Reason.AUTHORIZATION);
        }
    }

    private static void validateIdentity(MetaGateway.Identity identity, String expectedUsername) {
        if (identity == null || identity.userId() == null || !identity.userId().matches("[0-9]{1,100}")
                || identity.username() == null || !identity.username().strip().toLowerCase(Locale.ROOT).equals(expectedUsername)
                || !Set.of("BUSINESS", "MEDIA_CREATOR", "CREATOR").contains(identity.accountType())) {
            throw new MetaGatewayException(MetaGatewayException.Reason.AUTHORIZATION);
        }
    }

    private void requireEnabled() {
        if (!settings.enabled()) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Conexão Meta ainda não configurada neste ambiente."); }
    }

    private void requireOrigin(HttpServletRequest request) {
        var expected = settings.redirectUri();
        int expectedPort = expected.getPort() == -1 ? 443 : expected.getPort();
        if (!request.isSecure() || !request.getServerName().equalsIgnoreCase(expected.getHost())
                || request.getServerPort() != expectedPort) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesse o UniFEF Comunica pelo endereço HTTPS configurado antes de conectar.");
        }
    }

    private void record(User actor, UUID accountId, String action) {
        audit.save(new AuditLog(actor.getId(), action, "INSTAGRAM_ACCOUNT", accountId, "Official Instagram authorization; credentials omitted"));
    }
    private void recordOutcome(UUID actorId, UUID accountId, String action) {
        try {
            inTransaction(() -> audit.save(new AuditLog(actorId, action, "INSTAGRAM_ACCOUNT", accountId,
                    "Official Instagram authorization; credentials omitted")));
        } catch (RuntimeException ignored) {
            // Callback failure remains closed even if the audit storage is temporarily unavailable.
        }
    }
    private <T> T inTransaction(Supplier<T> action) { return transaction.execute(status -> action.get()); }
    private static ResponseStatusException conflict(String detail) { return new ResponseStatusException(HttpStatus.CONFLICT, detail); }
    private static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException exception) { throw new IllegalStateException("SHA-256 indisponível."); }
    }
    private record RefreshSnapshot(long accessVersion, long accountVersion, MetaConnectionStore.Connection connection) { }
}
