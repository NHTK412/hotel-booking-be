package com.example.hotelbooking.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.example.hotelbooking.model.Device;

@Repository
public interface DeviceRepository extends JpaRepository<Device, Long> {

    Optional<Device> findByDeviceType(String deviceType);

    Optional<Device> findFirstByUser_IdAndDeviceType(Long userId, String deviceType);

    List<Device> findByUser_Id(Long userId);

    boolean existsByDeviceType(String deviceType);

    void deleteByUser_IdAndDeviceType(Long userId, String deviceType);
}
