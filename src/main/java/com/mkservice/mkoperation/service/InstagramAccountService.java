package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.domain.AuditLog;
import com.mkservice.mkoperation.domain.Course;
import com.mkservice.mkoperation.domain.InstagramAccount;
import com.mkservice.mkoperation.domain.InstagramAccountType;
import com.mkservice.mkoperation.domain.Role;
import com.mkservice.mkoperation.domain.User;
import com.mkservice.mkoperation.dto.CreateInstagramAccountRequest;
import com.mkservice.mkoperation.dto.InstagramAccountResponse;
import com.mkservice.mkoperation.dto.UpdateInstagramAccountRequest;
import com.mkservice.mkoperation.repository.AuditLogRepository;
import com.mkservice.mkoperation.repository.CourseRepository;
import com.mkservice.mkoperation.repository.InstagramAccountRepository;
import com.mkservice.mkoperation.repository.MetaConnectionStore;
import com.mkservice.mkoperation.repository.UserCourseRepository;
import com.mkservice.mkoperation.integration.meta.MetaSettings;
import com.mkservice.mkoperation.security.CurrentActor;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class InstagramAccountService {
    private final InstagramAccountRepository accounts;
    private final CourseRepository courses;
    private final UserCourseRepository userCourses;
    private final AuditLogRepository audit;
    private final CurrentActor currentActor;
    private final MetaConnectionStore connections;
    private final MetaSettings metaSettings;

    public InstagramAccountService(InstagramAccountRepository accounts, CourseRepository courses,
            UserCourseRepository userCourses, AuditLogRepository audit, CurrentActor currentActor,
            MetaConnectionStore connections, MetaSettings metaSettings) {
        this.accounts = accounts;
        this.courses = courses;
        this.userCourses = userCourses;
        this.audit = audit;
        this.currentActor = currentActor;
        this.connections = connections;
        this.metaSettings = metaSettings;
    }

    @Transactional(readOnly = true)
    public Page<InstagramAccountResponse> list(Pageable pageable) {
        User actor = currentActor.requireUser();
        Pageable safe = safePage(pageable);
        Page<InstagramAccount> visible = actor.getRole() == Role.COORDINATION
                ? accounts.findVisibleToCoordinator(actor.getId(), safe) : accounts.findAll(safe);
        return visible.map(this::response);
    }

    @Transactional(readOnly = true)
    public InstagramAccountResponse get(UUID accountId) {
        User actor = currentActor.requireUser();
        InstagramAccount account = find(accountId, false);
        checkScope(actor, account);
        return response(account);
    }

    public InstagramAccountResponse create(CreateInstagramAccountRequest request) {
        User actor = requireRegistrant();
        if (request.type() == null) { throw invalid("Informe o tipo da conta."); }
        if ((request.type() == InstagramAccountType.COURSE) != (request.courseId() != null)) {
            throw invalid("Conta de curso exige curso; conta institucional não recebe vínculo de curso.");
        }
        Course course = null;
        if (request.courseId() != null) {
            checkCourseScope(actor, request.courseId());
            course = courses.findById(request.courseId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Curso não encontrado."));
            if (!course.isActive()) { throw invalid("O curso precisa estar ativo."); }
        }
        String username = request.username().strip().toLowerCase(Locale.ROOT);
        if (accounts.existsByUsername(username)
                || (request.type() == InstagramAccountType.INSTITUTIONAL
                    && accounts.existsByType(InstagramAccountType.INSTITUTIONAL))) {
            throw conflict("Perfil já cadastrado ou perfil institucional já definido.");
        }
        InstagramAccount account = accounts.saveAndFlush(new InstagramAccount(request.type(), course,
                username, request.displayName(), actor));
        record(actor, account, "INSTAGRAM_ACCOUNT_REGISTERED",
                "type=" + account.getType() + "; courseId=" + request.courseId() + "; username=" + username);
        return response(account);
    }

    public InstagramAccountResponse update(UUID accountId, UpdateInstagramAccountRequest request) {
        User actor = requireEditor();
        InstagramAccount account = find(accountId, true);
        checkScope(actor, account);
        checkVersion(account, request.version());
        String username = request.username().strip().toLowerCase(Locale.ROOT);
        if (accounts.existsByUsernameAndIdNot(username, accountId)) {
            throw conflict("Perfil já cadastrado.");
        }
        String previousUsername = account.getUsername();
        String previousName = account.getDisplayName();
        if (account.updateMetadata(username, request.displayName())) {
            if (!previousUsername.equals(account.getUsername()) && connections.invalidate(accountId)) {
                record(actor, account, "INSTAGRAM_DISCONNECTED", "Profile identity changed; authorization removed");
            }
            record(actor, account, "INSTAGRAM_ACCOUNT_UPDATED", "username=" + previousUsername + " -> "
                    + account.getUsername() + "; displayName=" + previousName + " -> " + account.getDisplayName());
            accounts.flush();
        }
        return response(account);
    }

    public InstagramAccountResponse changeStatus(UUID accountId, boolean active, Long version) {
        User actor = requireEditor();
        InstagramAccount account = find(accountId, true);
        checkScope(actor, account);
        checkVersion(account, version);
        if (account.setActive(active)) {
            if (!active && connections.invalidate(accountId)) {
                record(actor, account, "INSTAGRAM_DISCONNECTED", "Profile deactivated; authorization removed");
            }
            record(actor, account, "INSTAGRAM_ACCOUNT_STATUS_CHANGED", "active=" + !active + " -> " + active);
            accounts.flush();
        }
        return response(account);
    }

    private User requireRegistrant() {
        User actor = currentActor.requireUser();
        if (actor.getRole() != Role.MANAGEMENT && actor.getRole() != Role.MARKETING) { throw forbidden(); }
        return actor;
    }

    private User requireEditor() {
        User actor = currentActor.requireUser();
        if (actor.getRole() != Role.MANAGEMENT) { throw forbidden(); }
        return actor;
    }

    private InstagramAccount find(UUID id, boolean lock) {
        return (lock ? accounts.findLockedById(id) : accounts.findById(id))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Perfil não encontrado."));
    }

    private void checkScope(User actor, InstagramAccount account) {
        if (actor.getRole() == Role.COORDINATION) {
            if (account.getType() != InstagramAccountType.COURSE) { throw forbidden(); }
            checkCourseScope(actor, account.getCourse().getId());
            if (!account.getCourse().isActive()) { throw forbidden(); }
        }
    }

    private void checkCourseScope(User actor, UUID courseId) {
        if (actor.getRole() == Role.COORDINATION
                && !userCourses.existsByUserIdAndCourseId(actor.getId(), courseId)) { throw forbidden(); }
    }

    private void checkVersion(InstagramAccount account, Long expected) {
        if (expected == null || expected < 0) { throw invalid("Informe uma versão válida."); }
        if (account.getVersion() != expected) { throw conflict("O perfil foi alterado. Atualize os dados e tente novamente."); }
    }

    private InstagramAccountResponse response(InstagramAccount account) {
        boolean eligible = account.isActive() && (account.getCourse() == null || account.getCourse().isActive());
        String connectionStatus = connections.find(account.getId(), false)
                .map(connection -> connection.status(metaSettings.enabled(), account.getUsername(), eligible))
                .orElse("NOT_CONNECTED");
        return new InstagramAccountResponse(account.getId(), account.getType(),
                account.getCourse() == null ? null : account.getCourse().getId(),
                account.getUsername(), account.getDisplayName(), account.isActive(), connectionStatus, account.getVersion());
    }

    private void record(User actor, InstagramAccount account, String action, String details) {
        audit.save(new AuditLog(actor.getId(), action, "INSTAGRAM_ACCOUNT", account.getId(), details));
    }

    private static Pageable safePage(Pageable requested) {
        if (requested == null || requested.isUnpaged()) { return PageRequest.of(0, 20, Sort.by("displayName", "id")); }
        Sort sort = requested.getSort().isUnsorted() ? Sort.by("displayName") : requested.getSort();
        Set<String> allowed = Set.of("id", "username", "displayName", "type", "active", "createdAt");
        for (Sort.Order order : sort) {
            if (!allowed.contains(order.getProperty())) { throw invalid("Ordenação inválida."); }
        }
        return PageRequest.of(requested.getPageNumber(), Math.min(requested.getPageSize(), 100), sort.and(Sort.by("id")));
    }
    private static ResponseStatusException forbidden() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso ao perfil não permitido.");
    }
    private static ResponseStatusException invalid(String reason) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason); }
    private static ResponseStatusException conflict(String reason) { return new ResponseStatusException(HttpStatus.CONFLICT, reason); }
}
