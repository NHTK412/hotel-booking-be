package com.example.hotelbooking.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.example.hotelbooking.enums.MediaAssetStatusEnum;
import com.example.hotelbooking.model.MediaAsset;

@Repository
public interface MediaAssetRepository extends JpaRepository<MediaAsset, Long> {

    Optional<MediaAsset> findByObjectKey(String objectKey);

    List<MediaAsset> findByStatusAndCreatedAtBefore(MediaAssetStatusEnum status, LocalDateTime threshold);

    List<MediaAsset> findByStatusAndUpdatedAtBefore(MediaAssetStatusEnum status, LocalDateTime threshold);

    @Query(value = """
            SELECT (
                (SELECT COUNT(*) FROM users WHERE avatar_url = :key OR avatar_url LIKE CONCAT('%/', :key)) +
                (SELECT COUNT(*) FROM accommodations WHERE image = :key OR image LIKE CONCAT('%/', :key)) +
                (SELECT COUNT(*) FROM room_types WHERE image = :key OR image LIKE CONCAT('%/', :key)) +
                (SELECT COUNT(*) FROM room_images_preview WHERE image_preview = :key OR image_preview LIKE CONCAT('%/', :key))
            )
            """, nativeQuery = true)
    long countActiveReferences(@Param("key") String objectKey);
}
