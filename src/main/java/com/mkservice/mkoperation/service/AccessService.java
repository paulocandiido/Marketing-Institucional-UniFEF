package com.mkservice.mkoperation.service;

import com.mkservice.mkoperation.domain.AuditLog;
import com.mkservice.mkoperation.domain.Course;
import com.mkservice.mkoperation.domain.Role;
import com.mkservice.mkoperation.domain.User;
import com.mkservice.mkoperation.domain.UsernamePolicy;
import com.mkservice.mkoperation.domain.UserCourse;
import com.mkservice.mkoperation.dto.CourseResponse;
import com.mkservice.mkoperation.dto.CreateUserRequest;
import com.mkservice.mkoperation.dto.UserResponse;
import com.mkservice.mkoperation.dto.UserDirectoryView;
import com.mkservice.mkoperation.repository.AuditLogRepository;
import com.mkservice.mkoperation.repository.CourseRepository;
import com.mkservice.mkoperation.repository.UserCourseRepository;
import com.mkservice.mkoperation.repository.UserRepository;
import com.mkservice.mkoperation.security.CurrentActor;
import com.mkservice.mkoperation.security.PasswordPolicy;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.PropertySource;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional
@PropertySource("classpath:directory.properties")
public class AccessService {

    private final UserRepository users;
    private final CourseRepository courses;
    private final UserCourseRepository userCourses;
    private final AuditLogRepository auditLogs;
    private final CurrentActor currentActor;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher events;
    private final boolean localDemo;
    private final Set<String> technicalUsernames;

    public AccessService(UserRepository users, CourseRepository courses,
                         UserCourseRepository userCourses, AuditLogRepository auditLogs,
                         CurrentActor currentActor, PasswordEncoder passwordEncoder,
                         ApplicationEventPublisher events, Environment environment) {
        this.users = users;
        this.courses = courses;
        this.userCourses = userCourses;
        this.auditLogs = auditLogs;
        this.currentActor = currentActor;
        this.passwordEncoder = passwordEncoder;
        this.events = events;
        this.localDemo = environment.acceptsProfiles(Profiles.of("local-demo"));
        String configured = environment.getProperty("mkoperation.directory.technical-usernames", "");
        this.technicalUsernames = configured == null || configured.isBlank() ? Set.of()
                : java.util.Arrays.stream(configured.split(",", -1))
                    .map(UsernamePolicy::requireValid).collect(Collectors.toUnmodifiableSet());
    }

    @Transactional(readOnly = true)
    public UserResponse me() {
        return userResponse(currentActor.requireUser());
    }

    @Transactional(readOnly = true)
    public Page<UserResponse> listUsers(Pageable pageable) {
        return listUsers(pageable, UserDirectoryView.TEAM);
    }

    @Transactional(readOnly = true)
    public Page<UserResponse> listUsers(Pageable pageable, UserDirectoryView directory) {
        currentActor.requireManagement();
        Pageable safe = safePage(pageable, Set.of("name", "username", "email", "role", "active", "id"), "name");
        Page<User> visible;
        if (directory == UserDirectoryView.ALL) {
            visible = users.findAll(safe);
        } else if (technicalUsernames.isEmpty()) {
            visible = directory == UserDirectoryView.TECHNICAL ? Page.empty(safe) : users.findAll(safe);
        } else {
            visible = directory == UserDirectoryView.TECHNICAL
                    ? users.findTechnicalDirectory(Role.MANAGEMENT, technicalUsernames, safe)
                    : users.findTeamDirectory(Role.MANAGEMENT, technicalUsernames, safe);
        }
        return visible.map(this::userResponse);
    }

    public UserResponse createUser(CreateUserRequest request) {
        User actor = currentActor.requireManagement();
        String username = UsernamePolicy.requireValid(request.getUsername());
        String email = request.getEmail().strip().toLowerCase(Locale.ROOT);
        if (users.existsByUsername(username) || users.existsByEmailIgnoreCase(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Usuário ou e-mail já cadastrado.");
        }
        validatePassword(request.getPassword());
        User user = users.save(new User(request.getName(), username, email, request.getRole(),
                passwordEncoder.encode(request.getPassword())));
        audit(actor, "USER_CREATED", "USER", user.getId(), "role=" + user.getRole().name());
        return userResponse(user);
    }

    public UserResponse changeUserStatus(UUID userId, boolean active) {
        User actor = currentActor.requireManagement();
        users.lockAccessChanges();
        User target = users.findLockedById(userId)
                .orElseThrow(() -> notFound("Usuário não encontrado."));
        if(!active&&target.getRole()==Role.MANAGEMENT&&target.hasSystemAccess()
                &&users.countByRoleAndActiveTrueAndActivationPendingFalse(Role.MANAGEMENT)<=1){
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Mantenha ao menos uma pessoa da Direção com acesso ativo.");
        }
        if (target.isActive() != active) {
            if (active) {
                target.activate();
            } else {
                target.deactivate();
            }
            audit(actor, "USER_STATUS_CHANGED", "USER", userId, "active=" + active);
            events.publishEvent(new AccessRevokedEvent(userId));
        }
        return userResponse(target);
    }

    public UserResponse replaceUserCourses(UUID userId, Set<UUID> requestedCourseIds) {
        User actor = currentActor.requireManagement();
        User target = users.findLockedById(userId)
                .orElseThrow(() -> notFound("Usuário não encontrado."));
        if (target.getRole() != Role.COORDINATION) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Vínculos de curso são destinados a usuários da Coordenação.");
        }
        Set<UUID> requested = Set.copyOf(requestedCourseIds);
        Map<UUID, Course> selected = courses.findAllById(requested).stream()
                .collect(Collectors.toMap(Course::getId, Function.identity()));
        if (selected.size() != requested.size()
                || selected.values().stream().anyMatch(course -> !course.isActive())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Todos os cursos informados devem existir e estar ativos.");
        }
        List<UserCourse> existing = userCourses.findByUserId(userId);
        Set<UUID> existingIds = existing.stream().map(link -> link.getCourse().getId())
                .collect(Collectors.toSet());
        for (UserCourse link : existing) {
            if (!requested.contains(link.getCourse().getId())) {
                userCourses.delete(link);
                audit(actor, "USER_COURSE_UNLINKED", "COURSE", link.getCourse().getId(),
                        "userId=" + userId);
            }
        }
        for (UUID courseId : requested) {
            if (!existingIds.contains(courseId)) {
                userCourses.save(new UserCourse(target, selected.get(courseId)));
                audit(actor, "USER_COURSE_LINKED", "COURSE", courseId, "userId=" + userId);
            }
        }
        userCourses.flush();
        return userResponse(target);
    }

    public UserResponse changePublishingPermissions(UUID userId, boolean canPublish, boolean marketingLead) {
        User actor = currentActor.requireManagement();
        if (marketingLead) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A opção de liderança do Marketing foi retirada.");
        }
        User target = users.findLockedById(userId).orElseThrow(() -> notFound("Usuário não encontrado."));
        if (target.getRole() != Role.MARKETING) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A permissão pertence ao Marketing.");
        }
        if (target.canPublish() != canPublish || target.isMarketingLead() != marketingLead) {
            String before = "publish=" + target.canPublish() + ";lead=" + target.isMarketingLead();
            target.changePublishingPermissions(canPublish, marketingLead);
            audit(actor, "PUBLISHING_PERMISSIONS_CHANGED", "USER", userId,
                    before + " -> publish=" + canPublish + ";lead=" + marketingLead);
        }
        return userResponse(target);
    }

    @Transactional(readOnly = true)
    public Page<UserResponse> marketingMembers(Pageable pageable) {
        currentActor.requireManagement();
        return users.findByRole(Role.MARKETING,safePage(pageable,Set.of("name","username","id"),"name")).map(this::userResponse);
    }

    @Transactional(readOnly = true)
    public Page<CourseResponse> listCourses(Pageable pageable) {
        User actor = currentActor.requireUser();
        Pageable safe = safePage(pageable, Set.of("name", "active", "id"), "name");
        if (actor.getRole() != Role.COORDINATION) {
            return courses.findAll(safe).map(this::courseResponse);
        }
        List<CourseResponse> visible = userCourses.findByUserId(actor.getId()).stream()
                .map(UserCourse::getCourse).filter(Course::isActive).map(this::courseResponse)
                .sorted(courseComparator(safe.getSort())).toList();
        int start = (int) Math.min(safe.getOffset(), visible.size());
        int end = Math.min(start + safe.getPageSize(), visible.size());
        return new PageImpl<>(visible.subList(start, end), safe, visible.size());
    }

    @Transactional(readOnly = true)
    public CourseResponse getCourse(UUID courseId) {
        User actor = currentActor.requireUser();
        if (actor.getRole() == Role.COORDINATION
                && !userCourses.existsByUserIdAndCourseId(actor.getId(), courseId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Acesso ao curso não permitido.");
        }
        Course course = courses.findById(courseId)
                .orElseThrow(() -> notFound("Curso não encontrado."));
        if (actor.getRole() == Role.COORDINATION && !course.isActive()) {
            throw notFound("Curso não encontrado.");
        }
        return courseResponse(course);
    }

    public CourseResponse createCourse(String name) {
        User actor = currentActor.requireManagement();
        Course course = courses.save(new Course(name));
        audit(actor, "COURSE_CREATED", "COURSE", course.getId(), "Course registered");
        return courseResponse(course);
    }

    private UserResponse userResponse(User user) {
        Set<UUID> courseIds = userCourses.findByUserId(user.getId()).stream()
                .map(link -> link.getCourse().getId()).collect(Collectors.toSet());
        return new UserResponse(user.getId(), user.getName(), user.getUsername(), user.getEmail(),
                user.getRole(), user.isActive(), user.canPublish(), false, courseIds, user.isActivationPending());
    }

    private CourseResponse courseResponse(Course course) {
        return new CourseResponse(course.getId(), course.getName(), course.isActive());
    }

    private void audit(User actor, String action, String resourceType, UUID resourceId, String details) {
        auditLogs.save(new AuditLog(actor.getId(), action, resourceType, resourceId, details));
    }

    private void validatePassword(String password) {
        try {
            PasswordPolicy.validate(password, localDemo);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exception instanceof PasswordPolicy.CommonPasswordException ? "Escolha uma senha menos comum." : "Senha fora da política de segurança.");
        }
    }

    private static Pageable safePage(Pageable requested, Set<String> allowedSort, String defaultSort) {
        if (requested == null || requested.isUnpaged()) {
            return PageRequest.of(0, 20, Sort.by(defaultSort).ascending());
        }
        Sort sort = requested.getSort().isUnsorted() ? Sort.by(defaultSort).ascending() : requested.getSort();
        for (Sort.Order order : sort) {
            if (!allowedSort.contains(order.getProperty())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ordenação inválida.");
            }
        }
        return PageRequest.of(requested.getPageNumber(), Math.min(requested.getPageSize(), 100), sort);
    }

    private static Comparator<CourseResponse> courseComparator(Sort sort) {
        Comparator<CourseResponse> comparator = (left, right) -> 0;
        for (Sort.Order order : sort) {
            Comparator<CourseResponse> next = switch (order.getProperty()) {
                case "name" -> Comparator.comparing(CourseResponse::name, String.CASE_INSENSITIVE_ORDER);
                case "active" -> Comparator.comparing(CourseResponse::active);
                default -> Comparator.comparing(CourseResponse::id);
            };
            comparator = comparator.thenComparing(order.isAscending() ? next : next.reversed());
        }
        return comparator.thenComparing(CourseResponse::id);
    }

    private static ResponseStatusException notFound(String reason) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, reason);
    }
}
