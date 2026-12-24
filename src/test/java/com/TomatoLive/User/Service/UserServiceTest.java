package com.TomatoLive.User.Service;

import com.TomatoLive.User.Dto.CreateUserRequest;
import com.TomatoLive.User.Dto.UpdateUserRequest;
import com.TomatoLive.User.Dto.UserAddressRequest;
import com.TomatoLive.User.Dto.UserAddressResponse;
import com.TomatoLive.User.Dto.UserResponse;
import com.TomatoLive.User.Enums.Role;
import com.TomatoLive.User.Enums.UserStatus;
import com.TomatoLive.User.Exception.EmailAlreadyExistsException;
import com.TomatoLive.User.Exception.InvalidUserRequestException;
import com.TomatoLive.User.Exception.UserAddressNotFoundException;
import com.TomatoLive.User.Exception.UserNotFoundException;
import com.TomatoLive.User.Models.User;
import com.TomatoLive.User.Models.UserAddress;
import com.TomatoLive.User.Repository.UserAddressRepository;
import com.TomatoLive.User.Repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserAddressRepository userAddressRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private UserService userService;

    @Test
    void createUserNormalizesEmailAndHashesPassword() {
        CreateUserRequest request = new CreateUserRequest(
                "  Alice Doe  ",
                "  Alice@Example.COM ",
                "  +91-9876543210  ",
                "strongPass123",
                Role.CUSTOMER
        );
        UUID userId = UUID.randomUUID();
        when(userRepository.existsByEmailIgnoreCase("alice@example.com")).thenReturn(false);
        when(passwordEncoder.encode("strongPass123")).thenReturn("$2a$10$hashed");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User u = invocation.getArgument(0);
            u.setId(userId);
            u.setCreatedAt(Instant.now());
            u.setUpdatedAt(Instant.now());
            return u;
        });

        UserResponse response = userService.createUser(request);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        User saved = captor.getValue();

        assertEquals("Alice Doe", saved.getFullName());
        assertEquals("alice@example.com", saved.getEmail());
        assertEquals("+91-9876543210", saved.getPhone());
        assertEquals("$2a$10$hashed", saved.getPasswordHash());
        assertEquals(Role.CUSTOMER, saved.getRole());
        assertEquals(UserStatus.ACTIVE, saved.getStatus());
        assertFalse(saved.isEvalActor());

        assertEquals(userId, response.id());
        assertEquals("alice@example.com", response.email());
    }

    @Test
    void createUserThrowsConflictWhenEmailExists() {
        CreateUserRequest request = new CreateUserRequest(
                "Bob",
                "bob@example.com",
                null,
                "strongPass123",
                Role.RIDER
        );
        when(userRepository.existsByEmailIgnoreCase("bob@example.com")).thenReturn(true);

        assertThrows(EmailAlreadyExistsException.class, () -> userService.createUser(request));
        verify(userRepository, never()).save(any());
    }

    @Test
    void updateUserTrimsValuesAndRejectsBlankFullName() {
        UUID userId = UUID.randomUUID();
        User existing = buildUser(userId, "Alice", "alice@example.com", Role.CUSTOMER);
        existing.setPhone("1234567890");
        when(userRepository.findById(userId)).thenReturn(Optional.of(existing));
        when(userRepository.save(existing)).thenReturn(existing);

        UserResponse updated = userService.updateUser(userId, new UpdateUserRequest("  Alice Smith ", "   "));
        assertEquals("Alice Smith", updated.fullName());
        assertNull(updated.phone());

        assertThrows(
                InvalidUserRequestException.class,
                () -> userService.updateUser(userId, new UpdateUserRequest("   ", null))
        );
    }

    @Test
    void deactivateUserSetsStatusInactive() {
        UUID userId = UUID.randomUUID();
        User existing = buildUser(userId, "Alice", "alice@example.com", Role.CUSTOMER);
        when(userRepository.findById(userId)).thenReturn(Optional.of(existing));
        when(userRepository.save(existing)).thenReturn(existing);

        UserResponse response = userService.deactivateUser(userId);
        assertEquals(UserStatus.INACTIVE, response.status());
    }

    @Test
    void listUsersFiltersByRoleAndStatus() {
        Pageable pageable = PageRequest.of(0, 10);
        User rider = buildUser(UUID.randomUUID(), "Rider", "rider@example.com", Role.RIDER);
        Page<User> page = new PageImpl<>(List.of(rider), pageable, 1);

        when(userRepository.findByRoleAndStatus(Role.RIDER, UserStatus.ACTIVE, pageable)).thenReturn(page);
        when(userRepository.findByRole(Role.RIDER, pageable)).thenReturn(page);
        when(userRepository.findByStatus(UserStatus.ACTIVE, pageable)).thenReturn(page);
        when(userRepository.findAll(pageable)).thenReturn(page);

        assertEquals(1, userService.listUsers(Role.RIDER, UserStatus.ACTIVE, pageable).getTotalElements());
        assertEquals(1, userService.listUsers(Role.RIDER, null, pageable).getTotalElements());
        assertEquals(1, userService.listUsers(null, UserStatus.ACTIVE, pageable).getTotalElements());
        assertEquals(1, userService.listUsers(null, null, pageable).getTotalElements());
    }

    @Test
    void addAddressMarksFirstAddressAsDefault() {
        UUID userId = UUID.randomUUID();
        User user = buildUser(userId, "Alice", "alice@example.com", Role.CUSTOMER);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(userAddressRepository.countByUserId(userId)).thenReturn(0L);
        when(userAddressRepository.save(any(UserAddress.class))).thenAnswer(invocation -> {
            UserAddress a = invocation.getArgument(0);
            a.setId(UUID.randomUUID());
            return a;
        });

        UserAddressRequest request = new UserAddressRequest(
                " Home ", " 12 Main St ", "  ", " Bengaluru ", "KA", "560001", "IN",
                12.9716, 77.5946, " Ring bell ", false
        );

        UserAddressResponse response = userService.addAddress(userId, request);
        assertTrue(response.defaultAddress());
        assertEquals("Home", response.label());
        assertNull(response.addressLine2());
        verify(userAddressRepository, never()).clearDefaultAddresses(userId);
    }

    @Test
    void addAddressClearsPreviousDefaultWhenRequested() {
        UUID userId = UUID.randomUUID();
        User user = buildUser(userId, "Alice", "alice@example.com", Role.CUSTOMER);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(userAddressRepository.countByUserId(userId)).thenReturn(1L);
        when(userAddressRepository.save(any(UserAddress.class))).thenAnswer(invocation -> {
            UserAddress a = invocation.getArgument(0);
            a.setId(UUID.randomUUID());
            return a;
        });

        UserAddressRequest request = new UserAddressRequest(
                "Work", "42 MG Road", null, "Bengaluru", "KA", "560001", "IN",
                12.9756, 77.6066, null, true
        );

        UserAddressResponse response = userService.addAddress(userId, request);
        assertTrue(response.defaultAddress());
        verify(userAddressRepository).clearDefaultAddresses(userId);
    }

    @Test
    void deleteDefaultAddressPromotesMostRecentRemainingAddress() {
        UUID userId = UUID.randomUUID();
        UUID defaultId = UUID.randomUUID();
        User user = buildUser(userId, "Alice", "alice@example.com", Role.CUSTOMER);

        UserAddress currentDefault = UserAddress.builder()
                .id(defaultId)
                .user(user)
                .label("Home")
                .addressLine1("12 Main St")
                .city("Bengaluru")
                .latitude(12.97)
                .longitude(77.59)
                .defaultAddress(true)
                .build();
        UserAddress fallback = UserAddress.builder()
                .id(UUID.randomUUID())
                .user(user)
                .label("Work")
                .addressLine1("42 MG Road")
                .city("Bengaluru")
                .latitude(12.98)
                .longitude(77.60)
                .defaultAddress(false)
                .build();

        when(userRepository.existsById(userId)).thenReturn(true);
        when(userAddressRepository.findByIdAndUserId(defaultId, userId)).thenReturn(Optional.of(currentDefault));
        when(userAddressRepository.findByUserIdOrderByDefaultAddressDescCreatedAtDesc(userId))
                .thenReturn(List.of(fallback));

        userService.deleteAddress(userId, defaultId);

        verify(userAddressRepository).delete(currentDefault);
        verify(userAddressRepository).flush();
        assertTrue(fallback.isDefaultAddress());
        verify(userAddressRepository).save(fallback);
    }

    @Test
    void getAddressThrowsWhenUserOrAddressMissing() {
        UUID userId = UUID.randomUUID();
        UUID addressId = UUID.randomUUID();

        when(userRepository.existsById(userId)).thenReturn(false);
        assertThrows(UserNotFoundException.class, () -> userService.getAddress(userId, addressId));

        when(userRepository.existsById(userId)).thenReturn(true);
        when(userAddressRepository.findByIdAndUserId(addressId, userId)).thenReturn(Optional.empty());
        assertThrows(UserAddressNotFoundException.class, () -> userService.getAddress(userId, addressId));
    }

    private User buildUser(UUID id, String name, String email, Role role) {
        return User.builder()
                .id(id)
                .fullName(name)
                .email(email)
                .passwordHash("hashed")
                .role(role)
                .status(UserStatus.ACTIVE)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
    }
}
