package com.OrderPulse.User.Controller;

import com.OrderPulse.User.Dto.CreateUserRequest;
import com.OrderPulse.User.Dto.UpdateUserRequest;
import com.OrderPulse.User.Dto.UpdateUserStatusRequest;
import com.OrderPulse.User.Dto.UserAddressRequest;
import com.OrderPulse.User.Dto.UserAddressResponse;
import com.OrderPulse.User.Dto.UserResponse;
import com.OrderPulse.User.Enums.Role;
import com.OrderPulse.User.Enums.UserStatus;
import com.OrderPulse.User.Service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @PostMapping
    public ResponseEntity<UserResponse> createUser(@Valid @RequestBody CreateUserRequest request) {
        UserResponse created = userService.createUser(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping
    public ResponseEntity<Page<UserResponse>> listUsers(
            @RequestParam(required = false) Role role,
            @RequestParam(required = false) UserStatus status,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(userService.listUsers(role, status, pageable));
    }

    @GetMapping("/{userId}")
    public ResponseEntity<UserResponse> getUser(@PathVariable UUID userId) {
        return ResponseEntity.ok(userService.getUserById(userId));
    }

    @PatchMapping("/{userId}")
    public ResponseEntity<UserResponse> updateUser(
            @PathVariable UUID userId,
            @Valid @RequestBody UpdateUserRequest request
    ) {
        return ResponseEntity.ok(userService.updateUser(userId, request));
    }

    @PatchMapping("/{userId}/status")
    public ResponseEntity<UserResponse> updateUserStatus(
            @PathVariable UUID userId,
            @Valid @RequestBody UpdateUserStatusRequest request
    ) {
        return ResponseEntity.ok(userService.updateUserStatus(userId, request.status()));
    }

    @DeleteMapping("/{userId}")
    public ResponseEntity<Void> deactivateUser(@PathVariable UUID userId) {
        userService.deactivateUser(userId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{userId}/addresses")
    public ResponseEntity<UserAddressResponse> addAddress(
            @PathVariable UUID userId,
            @Valid @RequestBody UserAddressRequest request
    ) {
        UserAddressResponse created = userService.addAddress(userId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{addressId}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping("/{userId}/addresses")
    public ResponseEntity<List<UserAddressResponse>> listAddresses(@PathVariable UUID userId) {
        return ResponseEntity.ok(userService.listAddresses(userId));
    }

    @GetMapping("/{userId}/addresses/{addressId}")
    public ResponseEntity<UserAddressResponse> getAddress(
            @PathVariable UUID userId,
            @PathVariable UUID addressId
    ) {
        return ResponseEntity.ok(userService.getAddress(userId, addressId));
    }

    @PutMapping("/{userId}/addresses/{addressId}")
    public ResponseEntity<UserAddressResponse> updateAddress(
            @PathVariable UUID userId,
            @PathVariable UUID addressId,
            @Valid @RequestBody UserAddressRequest request
    ) {
        return ResponseEntity.ok(userService.updateAddress(userId, addressId, request));
    }

    @PatchMapping("/{userId}/addresses/{addressId}/default")
    public ResponseEntity<UserAddressResponse> setDefaultAddress(
            @PathVariable UUID userId,
            @PathVariable UUID addressId
    ) {
        return ResponseEntity.ok(userService.setDefaultAddress(userId, addressId));
    }

    @DeleteMapping("/{userId}/addresses/{addressId}")
    public ResponseEntity<Void> deleteAddress(
            @PathVariable UUID userId,
            @PathVariable UUID addressId
    ) {
        userService.deleteAddress(userId, addressId);
        return ResponseEntity.noContent().build();
    }
}
