package com.example.hotelbooking.storage;

import java.io.InputStream;

public interface StorageService {

    String DEFAULT_AVATAR_KEY = "hotel-avatars/defaults/default-avatar.png";

    String upload(String bucket, String objectPath, InputStream inputStream, long size, String contentType);

    void delete(String bucket, String objectPath);

    String resolvePublicUrl(String objectKeyOrUrl);

    String extractObjectKey(String objectKeyOrUrl);

    boolean isDefaultAsset(String objectKeyOrUrl);
}
