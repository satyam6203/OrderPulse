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
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final UserAddressRepository userAddressRepository;
    private final PasswordEncoder passwordEncoder;

    @Transactional
    public UserResponse createUser(CreateUserRequest request) {
        User saved = createUserEntity(
                request.fullName(),
                request.email(),
                request.phone(),
                request.password(),
                request.role(),
                false
        );
        return UserResponse.from(saved);
    }

    @Transactional
    public User createUserEntity(
            String fullName,
            String email,
            String phone,
            String rawPassword,
            Role role,
            boolean evalActor
    ) {
        String normalizedEmail = normalizeEmail(email);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new EmailAlreadyExistsException(normalizedEmail);
        }

        User user = User.builder()
                .fullName(trimRequired(fullName, "Full name"))
                .email(normalizedEmail)
                .phone(trimToNull(phone))
                .passwordHash(passwordEncoder.encode(rawPassword))
                .role(role)
                .status(UserStatus.ACTIVE)
                .emailVerified(evalActor)
                .evalActor(evalActor)
                .build();

        return userRepository.save(user);
    }

    @Transactional(readOnly = true)
    public UserResponse getUserById(UUID userId) {
        return UserResponse.from(getUserEntityById(userId));
    }

    @Transactional(readOnly = true)
    public User getUserEntityById(UUID userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new UserNotFoundException(userId));
    }

    @Transactional(readOnly = true)
    public UserResponse getUserByEmail(String email) {
        return UserResponse.from(getUserEntityByEmail(email));
    }

    @Transactional(readOnly = true)
    public User getUserEntityByEmail(String email) {
        String normalizedEmail = normalizeEmail(email);
        return userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new UserNotFoundException("User not found with email: " + normalizedEmail));
    }

    @Transactional(readOnly = true)
    public Page<UserResponse> listUsers(Role role, UserStatus status, Pageable pageable) {
        Page<User> page;
        if (role != null && status != null) {
            page = userRepository.findByRoleAndStatus(role, status, pageable);
        } else if (role != null) {
            page = userRepository.findByRole(role, pageable);
        } else if (status != null) {
            page = userRepository.findByStatus(status, pageable);
        } else {
            page = userRepository.findAll(pageable);
        }
        return page.map(UserResponse::from);
    }

    @Transactional
    public UserResponse updateUser(UUID userId, UpdateUserRequest request) {
        User user = getUserEntityById(userId);

        if (request.fullName() != null) {
            user.setFullName(trimRequired(request.fullName(), "Full name"));
        }
        if (request.phone() != null) {
            user.setPhone(trimToNull(request.phone()));
        }

        return UserResponse.from(userRepository.save(user));
    }

    @Transactional
    public UserResponse updateUserStatus(UUID userId, UserStatus status) {
        if (status == null) {
            throw new InvalidUserRequestException("Status is required");
        }
        User user = getUserEntityById(userId);
        user.setStatus(status);
        return UserResponse.from(userRepository.save(user));
    }

    @Transactional
    public UserResponse deactivateUser(UUID userId) {
        return updateUserStatus(userId, UserStatus.INACTIVE);
    }

    @Transactional
    public void markEmailVerified(UUID userId) {
        User user = getUserEntityById(userId);
        if (!user.isEmailVerified()) {
            user.setEmailVerified(true);
            userRepository.save(user);
        }
    }

    @Transactional
    public void recordLogin(UUID userId) {
        User user = getUserEntityById(userId);
        user.setLastLoginAt(Instant.now());
        userRepository.save(user);
    }

    @Transactional
    public long deleteEvalActors() {
        return userRepository.deleteByEvalActorTrue();
    }

    @Transactional
    public UserAddressResponse addAddress(UUID userId, UserAddressRequest request) {
        User user = getUserEntityById(userId);

        boolean hasAddresses = userAddressRepository.countByUserId(userId) > 0;
        boolean makeDefault = Boolean.TRUE.equals(request.defaultAddress()) || !hasAddresses;

        if (makeDefault && hasAddresses) {
            userAddressRepository.clearDefaultAddresses(userId);
        }

        UserAddress address = UserAddress.builder()
                .user(user)
                .label(trimRequired(request.label(), "Label"))
                .addressLine1(trimRequired(request.addressLine1(), "Address line 1"))
                .addressLine2(trimToNull(request.addressLine2()))
                .city(trimRequired(request.city(), "City"))
                .state(trimToNull(request.state()))
                .postalCode(trimToNull(request.postalCode()))
                .country(trimToNull(request.country()))
                .latitude(request.latitude())
                .longitude(request.longitude())
                .deliveryInstructions(trimToNull(request.deliveryInstructions()))
                .defaultAddress(makeDefault)
                .build();

        return UserAddressResponse.from(userAddressRepository.save(address));
    }

    @Transactional(readOnly = true)
    public List<UserAddressResponse> listAddresses(UUID userId) {
        ensureUserExists(userId);
        return userAddressRepository.findByUserIdOrderByDefaultAddressDescCreatedAtDesc(userId)
                .stream()
                .map(UserAddressResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public UserAddressResponse getAddress(UUID userId, UUID addressId) {
        ensureUserExists(userId);
        UserAddress address = findUserAddressOrThrow(userId, addressId);
        return UserAddressResponse.from(address);
    }

    @Transactional
    public UserAddressResponse updateAddress(UUID userId, UUID addressId, UserAddressRequest request) {
        ensureUserExists(userId);
        UserAddress address = findUserAddressOrThrow(userId, addressId);

        if (Boolean.TRUE.equals(request.defaultAddress())) {
            userAddressRepository.clearOtherDefaultAddresses(userId, addressId);
            address.setDefaultAddress(true);
        } else if (Boolean.FALSE.equals(request.defaultAddress())) {
            address.setDefaultAddress(false);
        }

        address.setLabel(trimRequired(request.label(), "Label"));
        address.setAddressLine1(trimRequired(request.addressLine1(), "Address line 1"));
        address.setAddressLine2(trimToNull(request.addressLine2()));
        address.setCity(trimRequired(request.city(), "City"));
        address.setState(trimToNull(request.state()));
        address.setPostalCode(trimToNull(request.postalCode()));
        address.setCountry(trimToNull(request.country()));
        address.setLatitude(request.latitude());
        address.setLongitude(request.longitude());
        address.setDeliveryInstructions(trimToNull(request.deliveryInstructions()));

        return UserAddressResponse.from(userAddressRepository.save(address));
    }

    @Transactional
    public UserAddressResponse setDefaultAddress(UUID userId, UUID addressId) {
        ensureUserExists(userId);
        UserAddress address = findUserAddressOrThrow(userId, addressId);
        userAddressRepository.clearOtherDefaultAddresses(userId, addressId);
        address.setDefaultAddress(true);
        return UserAddressResponse.from(userAddressRepository.save(address));
    }

    @Transactional
    public void deleteAddress(UUID userId, UUID addressId) {
        ensureUserExists(userId);
        UserAddress address = findUserAddressOrThrow(userId, addressId);
        boolean wasDefault = address.isDefaultAddress();

        userAddressRepository.delete(address);
        userAddressRepository.flush();

        if (wasDefault) {
            List<UserAddress> remaining = userAddressRepository
                    .findByUserIdOrderByDefaultAddressDescCreatedAtDesc(userId);
            if (!remaining.isEmpty()) {
                UserAddress nextDefault = remaining.getFirst();
                nextDefault.setDefaultAddress(true);
                userAddressRepository.save(nextDefault);
            }
        }
    }

    private void ensureUserExists(UUID userId) {
        if (!userRepository.existsById(userId)) {
            throw new UserNotFoundException(userId);
        }
    }

    private UserAddress findUserAddressOrThrow(UUID userId, UUID addressId) {
        return userAddressRepository.findByIdAndUserId(addressId, userId)
                .orElseThrow(() -> new UserAddressNotFoundException(addressId, userId));
    }

    private String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new InvalidUserRequestException("Email must not be blank");
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private String trimRequired(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new InvalidUserRequestException(fieldName + " must not be blank");
        }
        return value.trim();
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
