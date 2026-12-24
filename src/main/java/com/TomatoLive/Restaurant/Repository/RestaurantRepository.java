package com.TomatoLive.Restaurant.Repository;

import com.TomatoLive.Restaurant.Enums.RestaurantStatus;
import com.TomatoLive.Restaurant.Models.Restaurant;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface RestaurantRepository extends JpaRepository<Restaurant, UUID> {

    Page<Restaurant> findByStatus(RestaurantStatus status, Pageable pageable);

    Page<Restaurant> findByCityIgnoreCase(String city, Pageable pageable);

    Page<Restaurant> findByStatusAndCityIgnoreCase(RestaurantStatus status, String city, Pageable pageable);

    List<Restaurant> findByOwnerId(UUID ownerId);

    long deleteByEvalActorTrue();
}
