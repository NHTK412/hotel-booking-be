package com.example.hotelbooking.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.example.hotelbooking.enums.BookingStatusEnum;
import com.example.hotelbooking.enums.UserRoleEnum;
import com.example.hotelbooking.model.User;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    List<User> findByRoleAndIsDeletedFalse(UserRoleEnum role);

    List<User> findByEmailInIgnoreCaseAndIsDeletedFalse(Collection<String> emails);

    @Query("""
            SELECT DISTINCT u FROM User u
            JOIN u.favoriteAccommodations a
            WHERE a.accommodationId = :accommodationId
              AND u.isDeleted = false
              AND u.role = com.example.hotelbooking.enums.UserRoleEnum.ROLE_CUSTOMER
            """)
    List<User> findFavoritedCustomersByAccommodationId(@Param("accommodationId") Long accommodationId);

    @Query("""
            SELECT DISTINCT u FROM User u
            JOIN u.favoriteAccommodations a
            WHERE u.isDeleted = false
              AND u.role = com.example.hotelbooking.enums.UserRoleEnum.ROLE_CUSTOMER
            """)
    List<User> findAllFavoritedCustomers();

    @Query("""
            SELECT DISTINCT b.user FROM Booking b
            WHERE b.user IS NOT NULL
              AND b.user.isDeleted = false
              AND b.user.role = com.example.hotelbooking.enums.UserRoleEnum.ROLE_CUSTOMER
              AND b.room.roomType.accommodation.accommodationId = :accommodationId
              AND b.status IN :statuses
            """)
    List<User> findPastGuestsByAccommodationId(
            @Param("accommodationId") Long accommodationId,
            @Param("statuses") Collection<BookingStatusEnum> statuses);

    @Query("""
            SELECT DISTINCT b.user FROM Booking b
            WHERE b.user IS NOT NULL
              AND b.user.isDeleted = false
              AND b.user.role = com.example.hotelbooking.enums.UserRoleEnum.ROLE_CUSTOMER
              AND b.status IN :statuses
            """)
    List<User> findAllPastGuests(@Param("statuses") Collection<BookingStatusEnum> statuses);
}
