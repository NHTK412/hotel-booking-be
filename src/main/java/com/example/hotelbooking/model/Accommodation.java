package com.example.hotelbooking.model;

import java.util.List;

import com.example.hotelbooking.enums.AccommodationTypeEnum;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "Accommodations", indexes = {
    @Index(name = "idx_accommodation_geohash", columnList = "geohash"),
    @Index(name = "idx_accommodation_location_deleted", columnList = "locationId, isDeleted"),
    @Index(name = "idx_accommodation_type_deleted", columnList = "type, isDeleted")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class Accommodation extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "accommodationId")
    private Long accommodationId;

    @Column(name = "isDeleted", nullable = false)
    private Boolean isDeleted = false;

    @Column(name = "deleted_at")
    private java.time.LocalDateTime deletedAt;

    @Column(name = "deleted_by")
    private Long deletedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "approval_status", nullable = false, columnDefinition = "ENUM('PENDING','APPROVED','REJECTED','SUSPENDED')")
    private com.example.hotelbooking.enums.ApprovalStatusEnum approvalStatus = com.example.hotelbooking.enums.ApprovalStatusEnum.APPROVED;

    @Column(name = "approval_reason", length = 500)
    private String approvalReason;

    @Column(name = "accommodationName", nullable = false)
    private String accommodationName;

    @Column(name = "description")
    private String description;

    @Column(name = "address", nullable = false)
    private String address;

    // district_name: quận/huyện
    @Column(name = "district", nullable = false)
    private String district;

    @Column(name = "city", nullable = false)
    private String city;

    @Column(name = "latitude")
    private Double latitude;

    @Column(name = "longitude")
    private Double longitude;

    @Column(name = "image")
    private String image;

    @Enumerated(EnumType.STRING)
    @Column(name = "type")
    private AccommodationTypeEnum type;

    @OneToMany(mappedBy = "accommodation")
    private List<RoomType> rooms;

    @OneToMany(mappedBy = "accommodation")
    private List<AccommodationStaff> staffMembers;

    @ManyToMany
    @JoinTable(name = "Accommodations_UserFavorites", joinColumns = @JoinColumn(name = "accommodationId"), inverseJoinColumns = @JoinColumn(name = "userId"))
    private List<User> favoritedByUsers;

    // Thêm cột này để lưu mã hash vị trí địa lý
    @Column(name = "geohash", length = 12)
    private String geohash;

    @ManyToOne(fetch = jakarta.persistence.FetchType.LAZY)
    @JoinColumn(name = "locationId", nullable = false)
    private Location location;
}
