package com.example.hotelbooking.config;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;

import jakarta.annotation.PostConstruct;

@Configuration
public class FirebaseConfig {

    private static final Logger log = LoggerFactory.getLogger(FirebaseConfig.class);

    @Value("${firebase.enabled:true}")
    private boolean firebaseEnabled;

    @Value("${firebase.service-account-key-path:}")
    private String serviceAccountKeyPath;

    @PostConstruct
    public void init() throws IOException {
        if (!firebaseEnabled) {
            log.info("Firebase Admin SDK is disabled via configuration (firebase.enabled=false).");
            return;
        }
        if (serviceAccountKeyPath == null || serviceAccountKeyPath.isBlank()) {
            log.warn("Firebase service account path is empty; skipping FirebaseApp initialization.");
            return;
        }
        Path path = Path.of(serviceAccountKeyPath);
        if (!Files.exists(path)) {
            log.warn("Firebase service account file not found at '{}'; skipping FirebaseApp initialization.", path);
            return;
        }

        try (FileInputStream serviceAccount = new FileInputStream(path.toFile())) {
            FirebaseOptions options = FirebaseOptions.builder()
                    .setCredentials(GoogleCredentials.fromStream(serviceAccount))
                    .build();

            if (FirebaseApp.getApps().isEmpty()) {
                FirebaseApp.initializeApp(options);
                log.info("FirebaseApp initialized successfully.");
            }
        }
    }
}
