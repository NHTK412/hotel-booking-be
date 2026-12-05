package com.example.hotelbooking.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.example.hotelbooking.exception.InvalidCredentialsException;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseToken;

@Component
public class FirebaseTokenVerifier {

    private static final Logger log = LoggerFactory.getLogger(FirebaseTokenVerifier.class);

    public record VerifiedOAuthIdentity(
            String uid,
            String email,
            boolean emailVerified,
            String name,
            String picture) {
    }

    public VerifiedOAuthIdentity verifyIdToken(String idToken) {
        if (idToken == null || idToken.isBlank()) {
            throw new InvalidCredentialsException("OAuth ID Token không được để trống.");
        }
        if (FirebaseApp.getApps().isEmpty()) {
            log.error("FirebaseApp is not initialized; rejecting OAuth login.");
            throw new InvalidCredentialsException("Dịch vụ xác thực OAuth hiện không khả dụng.");
        }
        try {
            FirebaseToken decoded = FirebaseAuth.getInstance().verifyIdToken(idToken.trim(), true);
            String uid = decoded.getUid();
            if (uid == null || uid.isBlank()) {
                throw new InvalidCredentialsException("Không xác định được danh tính từ OAuth ID Token.");
            }
            String name = decoded.getName();
            if (name == null || name.isBlank()) {
                Object claimName = decoded.getClaims().get("name");
                if (claimName instanceof String s && !s.isBlank()) {
                    name = s;
                }
            }
            return new VerifiedOAuthIdentity(
                    uid,
                    decoded.getEmail(),
                    decoded.isEmailVerified(),
                    name,
                    decoded.getPicture());
        } catch (FirebaseAuthException ex) {
            log.warn("Rejected invalid/expired/revoked Firebase ID Token: {}", ex.getAuthErrorCode());
            throw new InvalidCredentialsException("OAuth ID Token không hợp lệ, đã hết hạn hoặc đã bị thu hồi.");
        } catch (InvalidCredentialsException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("Rejected malformed OAuth ID Token: {}", ex.getClass().getSimpleName());
            throw new InvalidCredentialsException("Định dạng OAuth ID Token không hợp lệ.");
        }
    }
}
