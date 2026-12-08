package com.example.hotelbooking.util;

/**
 * Chuẩn hóa chuỗi địa chỉ đầy đủ (địa chỉ chi tiết + tỉnh/thành phố),
 * tránh lặp lại tên thành phố nếu địa chỉ chi tiết đã chứa sẵn.
 */
public final class AddressFormatUtil {

    private AddressFormatUtil() {
    }

    public static String formatFullAddress(String address, String city) {
        String trimmedAddress = address != null ? address.trim() : "";
        String trimmedCity = city != null ? city.trim() : "";

        if (trimmedAddress.isEmpty() && trimmedCity.isEmpty()) {
            return address;
        }
        if (trimmedAddress.isEmpty()) {
            return trimmedCity;
        }
        if (trimmedCity.isEmpty()
                || trimmedAddress.toLowerCase().contains(trimmedCity.toLowerCase())) {
            return trimmedAddress;
        }
        return trimmedAddress + ", " + trimmedCity;
    }
}
