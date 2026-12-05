package com.mkservice.mkoperation.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class UserTest {

    @Test
    void deactivationAndReactivationKeepOldAccessVersionsRevoked() {
        User user = coordinator();
        long originalAccessVersion = user.getAccessVersion();

        user.deactivate();
        assertThat(user.isActive()).isFalse();
        assertThat(user.getAccessVersion()).isGreaterThan(originalAccessVersion);
        long revokedAccessVersion = user.getAccessVersion();

        user.activate();
        assertThat(user.isActive()).isTrue();
        assertThat(user.getAccessVersion()).isGreaterThan(revokedAccessVersion);
        assertThat(user.getAccessVersion()).isNotEqualTo(originalAccessVersion);
    }

    @Test
    void roleChangesInvalidateExistingAccessWithoutChangingItForRepeatedAssignments() {
        User user = coordinator();
        long originalAccessVersion = user.getAccessVersion();

        user.changeRole(Role.MARKETING);
        assertThat(user.getAccessVersion()).isGreaterThan(originalAccessVersion);
        long changedAccessVersion = user.getAccessVersion();

        user.changeRole(Role.MARKETING);
        user.activate();
        assertThat(user.getAccessVersion()).isEqualTo(changedAccessVersion);
    }

    @Test
    void passwordHashChangesInvalidateExistingAccess() {
        User user = coordinator();
        long originalAccessVersion = user.getAccessVersion();

        user.changePasswordHash("synthetic-replacement-hash");

        assertThat(user.getAccessVersion()).isGreaterThan(originalAccessVersion);
        long changedAccessVersion = user.getAccessVersion();
        user.changePasswordHash("synthetic-replacement-hash");
        assertThat(user.getAccessVersion()).isEqualTo(changedAccessVersion);
    }

    @Test
    void blankPasswordHashesAreRejectedWithoutInvalidatingCurrentAccess() {
        User user = coordinator();
        long originalAccessVersion = user.getAccessVersion();

        assertThatIllegalArgumentException().isThrownBy(() -> user.changePasswordHash(" "));
        assertThat(user.getAccessVersion()).isEqualTo(originalAccessVersion);
    }

    @Test
    void usernameAndEmailAreNormalized() {
        User user = new User(" Coordinator ", " Coordinator ", " Coordinator@Example.Invalid ",
                Role.COORDINATION, "synthetic-hash");

        assertThat(user.getName()).isEqualTo("Coordinator");
        assertThat(user.getUsername()).isEqualTo("coordinator");
        assertThat(user.getEmail()).isEqualTo("coordinator@example.invalid");
    }

    @Test
    void spacedUsernameUsesCanonicalIdentityWithoutChangingDisplayName() {
        User user = new User("Guilherme Moraes", "  Guilherme   Moraes  ", "gm@example.invalid",
                Role.COORDINATION, "synthetic-hash");
        assertThat(user.getUsername()).isEqualTo("guilherme moraes");
        assertThat(user.getName()).isEqualTo("Guilherme Moraes");
    }

    private User coordinator() {
        return new User("Coordinator", "coordinator", "coordinator@example.invalid",
                Role.COORDINATION, "synthetic-hash");
    }
}
