package com.OrderPulse.User.Controller;

import com.OrderPulse.Auth.DTO.AuthenticatedUser;
import com.OrderPulse.User.Dto.UpdateUserRequest;
import com.OrderPulse.User.Dto.UserAddressRequest;
import com.OrderPulse.User.Dto.UserResponse;
import com.OrderPulse.User.Enums.Role;
import com.OrderPulse.User.Enums.UserStatus;
import com.OrderPulse.User.Service.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserControllerSecurityTest {

    @Mock
    private UserService userService;

    @Test
    void adminEndpointsRequireAdminRole() throws Exception {
        Method createUser = UserController.class.getMethod("createUser", com.OrderPulse.User.Dto.CreateUserRequest.class);
        Method listUsers = UserController.class.getMethod("listUsers", Role.class, UserStatus.class, org.springframework.data.domain.Pageable.class);
        Method updateStatus = UserController.class.getMethod("updateUserStatus", UUID.class, com.OrderPulse.User.Dto.UpdateUserStatusRequest.class);

        assertThat(createUser.getAnnotation(PreAuthorize.class).value()).isEqualTo("hasRole('ADMIN')");
        assertThat(listUsers.getAnnotation(PreAuthorize.class).value()).isEqualTo("hasRole('ADMIN')");
        assertThat(updateStatus.getAnnotation(PreAuthorize.class).value()).isEqualTo("hasRole('ADMIN')");
    }

    @Test
    void nonOwnerCannotAccessOrModifyAnotherUser() {
        UserController controller = new UserController(userService);
        UUID ownerId = UUID.randomUUID();
        UUID otherId = UUID.randomUUID();
        AuthenticatedUser attacker = new AuthenticatedUser(otherId, Role.CUSTOMER, "jti-1", Instant.now().plusSeconds(600));
        UserAddressRequest addr = new UserAddressRequest("Home", "Line 1", null, "City", null, null, null, 12.9, 77.6, null, true);

        assertThatThrownBy(() -> controller.getUser(attacker, ownerId))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.updateUser(attacker, ownerId, new UpdateUserRequest("Hack", null)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.deactivateUser(attacker, ownerId))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.addAddress(attacker, ownerId, addr))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.listAddresses(attacker, ownerId))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void ownerAndAdminCanReadUser() {
        UserController controller = new UserController(userService);
        UUID ownerId = UUID.randomUUID();
        UserResponse resp = new UserResponse(ownerId, "Owner", "o@test.com", null, Role.CUSTOMER, UserStatus.ACTIVE, false, false, null, Instant.now(), Instant.now());
        when(userService.getUserById(ownerId)).thenReturn(resp);

        AuthenticatedUser owner = new AuthenticatedUser(ownerId, Role.CUSTOMER, "jti-2", Instant.now().plusSeconds(600));
        AuthenticatedUser admin = new AuthenticatedUser(UUID.randomUUID(), Role.ADMIN, "jti-3", Instant.now().plusSeconds(600));

        assertThat(controller.getUser(owner, ownerId).getBody()).isEqualTo(resp);
        assertThat(controller.getUser(admin, ownerId).getBody()).isEqualTo(resp);
    }
}
