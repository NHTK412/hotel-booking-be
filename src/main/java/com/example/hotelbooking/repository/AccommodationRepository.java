package com.example.hotelbooking.repository;

import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.example.hotelbooking.enums.AccommodationTypeEnum;
import com.example.hotelbooking.enums.ApprovalStatusEnum;
import com.example.hotelbooking.model.Accommodation;

@Repository
public interface AccommodationRepository extends JpaRepository<Accommodation, Long> {

        Page<Accommodation> findByIsDeletedFalse(Pageable pageable);

        Page<Accommodation> findByIsDeletedFalseAndType(Pageable pageable, AccommodationTypeEnum type);

        Page<Accommodation> findByIsDeletedFalseAndFavoritedByUsers_id(Pageable pageable, Long id);

        @Query("""
                        SELECT a FROM Accommodation a
                        WHERE a.isDeleted = false
                        AND a.geohash LIKE :prefix%
                        """)
        List<Accommodation> findNearby(@Param("prefix") String prefix);

        @Query("""
                        SELECT a FROM Accommodation a
                        WHERE a.isDeleted = false
                        AND a.geohash LIKE :prefix%
                        AND a.type = :type
                        """)
        List<Accommodation> findNearbyWithType(@Param("prefix") String prefix, @Param("type") AccommodationTypeEnum type);

        @Query("""
                        SELECT a FROM Accommodation a
                        WHERE a.isDeleted = false
                        AND SUBSTRING(a.geohash, 1, :prefixLen) IN :prefixes
                        """)
        List<Accommodation> findNearbyInPrefixes(@Param("prefixes") List<String> prefixes, @Param("prefixLen") int prefixLen);

        @Query("""
                        SELECT a FROM Accommodation a
                        WHERE a.isDeleted = false
                        AND SUBSTRING(a.geohash, 1, :prefixLen) IN :prefixes
                        AND a.type = :type
                        """)
        List<Accommodation> findNearbyInPrefixesWithType(
                        @Param("prefixes") List<String> prefixes,
                        @Param("prefixLen") int prefixLen,
                        @Param("type") AccommodationTypeEnum type);

        @Query("""
                        SELECT a FROM Accommodation a WHERE a.isDeleted = false AND
                        (LOWER(a.accommodationName) LIKE LOWER(CONCAT('%', :keyword, '%')) OR
                                LOWER(a.description) LIKE LOWER(CONCAT('%', :keyword, '%')))
                                """)
        Page<Accommodation> searchByKeyword(@Param("keyword") String keyword, Pageable pageable);

        @Query("""
                        SELECT a
                        FROM Accommodation a
                        WHERE (:includeDeleted = true OR a.isDeleted = false)
                        AND (:locationId IS NULL OR a.location.locationId = :locationId)
                        AND (:province IS NULL OR LOWER(a.location.provinceName) LIKE LOWER(CONCAT('%', :province, '%')))
                        AND (:type IS NULL OR a.type = :type)
                                """)
        Page<Accommodation> findWithFilters(Pageable pageable, @Param("locationId") Long locationId,
                        @Param("province") String province,
                        @Param("type") AccommodationTypeEnum type, @Param("includeDeleted") Boolean includeDeleted);

        @Query("""
                        SELECT a
                        FROM Accommodation a
                        WHERE (:includeDeleted = true OR a.isDeleted = false)
                        AND (:locationId IS NULL OR a.location.locationId = :locationId)
                        AND (:province IS NULL OR LOWER(a.location.provinceName) LIKE LOWER(CONCAT('%', :province, '%')))
                        AND (:type IS NULL OR a.type = :type)
                        ORDER BY COALESCE(
                                (SELECT AVG(CAST(rt.star AS double))
                                        FROM RoomType rt
                                        WHERE rt.accommodation.accommodationId = a.accommodationId
                                        AND rt.isDeleted = false
                                        AND rt.star IS NOT NULL),
                                0.0) DESC
                                """)
        Page<Accommodation> findWithFiltersSortedByStar(@Param("locationId") Long locationId,
                        @Param("province") String province,
                        @Param("type") AccommodationTypeEnum type, @Param("includeDeleted") Boolean includeDeleted,
                        Pageable pageable);

        @Query("""
                        SELECT a
                        FROM Accommodation a
                        WHERE a.isDeleted = false
                        AND (:locationId IS NULL OR a.location.locationId = :locationId)
                        AND (:type IS NULL OR a.type = :type)
                                """)
        Page<Accommodation> findByIsDeletedFalseAndLocationId(Pageable pageable, @Param("locationId") Long locationId,
                        @Param("type") AccommodationTypeEnum type);

        @Query("""
                        SELECT a
                        FROM Accommodation a
                        WHERE a.isDeleted = false
                        AND (:locationId IS NULL OR a.location.locationId = :locationId)
                        AND (:type IS NULL OR a.type = :type)
                        ORDER BY COALESCE(
                                (SELECT AVG(CAST(rt.star AS double))
                                        FROM RoomType rt
                                        WHERE rt.accommodation.accommodationId = a.accommodationId
                                        AND rt.isDeleted = false
                                        AND rt.star IS NOT NULL),
                                0.0) DESC
                                """)
        Page<Accommodation> findByLocationIdAndTypeSortedByStar(@Param("locationId") Long locationId,
                        @Param("type") AccommodationTypeEnum type, Pageable pageable);

        @Query("""
                        SELECT a
                        FROM Accommodation a
                        WHERE a.latitude IS NOT NULL AND a.longitude IS NOT NULL
                        AND (:deletedOnly = true AND a.isDeleted = true
                             OR :deletedOnly = false AND (:includeDeleted = true OR a.isDeleted = false))
                        AND (:minLat IS NULL OR a.latitude >= :minLat)
                        AND (:maxLat IS NULL OR a.latitude <= :maxLat)
                        AND (:minLng IS NULL OR a.longitude >= :minLng)
                        AND (:maxLng IS NULL OR a.longitude <= :maxLng)
                        AND (:city IS NULL OR LOWER(a.city) LIKE LOWER(CONCAT('%', :city, '%')))
                        AND (:type IS NULL OR a.type = :type)
                        AND (:approvalStatus IS NULL OR a.approvalStatus = :approvalStatus)
                        ORDER BY a.accommodationId DESC
                        """)
        Page<Accommodation> findForAdminMap(
                        @Param("minLat") Double minLat,
                        @Param("maxLat") Double maxLat,
                        @Param("minLng") Double minLng,
                        @Param("maxLng") Double maxLng,
                        @Param("city") String city,
                        @Param("type") AccommodationTypeEnum type,
                        @Param("approvalStatus") ApprovalStatusEnum approvalStatus,
                        @Param("includeDeleted") boolean includeDeleted,
                        @Param("deletedOnly") boolean deletedOnly,
                        Pageable pageable);
}
