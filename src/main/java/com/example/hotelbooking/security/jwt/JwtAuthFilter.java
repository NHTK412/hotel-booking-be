package com.example.hotelbooking.security.jwt;

import java.io.IOException;
import java.util.List;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetails;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.example.hotelbooking.enums.StatusEnum;
import com.example.hotelbooking.model.User;
import com.example.hotelbooking.model.UserAuthProvider;
import com.example.hotelbooking.repository.UserAuthProviderRepository;
import com.example.hotelbooking.security.CustomUserDetails;
import com.example.hotelbooking.security.SessionTokenManager;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;
    private final UserAuthProviderRepository userAuthProviderRepository;
    private final SessionTokenManager sessionTokenManager;

    public JwtAuthFilter(
            JwtUtil jwtUtil,
            UserAuthProviderRepository userAuthProviderRepository,
            SessionTokenManager sessionTokenManager) {
        this.jwtUtil = jwtUtil;
        this.userAuthProviderRepository = userAuthProviderRepository;
        this.sessionTokenManager = sessionTokenManager;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        final String authorizationHeader = request.getHeader("Authorization");

        if (authorizationHeader == null || !authorizationHeader.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }

        final String token = authorizationHeader.substring(7).trim();

        if (!jwtUtil.isTokenValid(token)) {
            request.setAttribute("auth_error_code", "TOKEN_EXPIRED");
            request.setAttribute("auth_error_message", "Access Token không hợp lệ hoặc đã hết hạn.");
            filterChain.doFilter(request, response);
            return;
        }

        final String jti = jwtUtil.getJti(token);
        if (sessionTokenManager.isAccessTokenBlacklisted(jti)) {
            request.setAttribute("auth_error_code", "TOKEN_REVOKED");
            request.setAttribute("auth_error_message", "Phiên đăng nhập đã đăng xuất hoặc bị thu hồi.");
            filterChain.doFilter(request, response);
            return;
        }

        final String providerId = jwtUtil.getProviderId(token);
        UserAuthProvider userAuthProvider = userAuthProviderRepository.findByProviderUserId(providerId)
                .orElse(null);

        if (userAuthProvider != null && userAuthProvider.getUser() != null) {
            User user = userAuthProvider.getUser();

            if (Boolean.TRUE.equals(user.getIsDeleted())
                    || user.getIsActive() == null
                    || !user.getIsActive()
                    || user.getStatus() == StatusEnum.INACTIVE) {
                request.setAttribute("auth_error_code", "ACCOUNT_LOCKED");
                request.setAttribute("auth_error_message", "Tài khoản đã bị khóa hoặc không còn hoạt động.");
                filterChain.doFilter(request, response);
                return;
            }

            long issuedAtMs = jwtUtil.getIssuedAtMs(token);
            if (sessionTokenManager.isTokenRevokedForUser(user.getId(), issuedAtMs)) {
                request.setAttribute("auth_error_code", "TOKEN_REVOKED");
                request.setAttribute("auth_error_message", "Phiên đăng nhập đã bị thu hồi, vui lòng đăng nhập lại.");
                filterChain.doFilter(request, response);
                return;
            }

            CustomUserDetails userDetails = CustomUserDetails.builder()
                    .userId(user.getId())
                    .providerId(userAuthProvider.getProviderUserId())
                    .role(user.getRole())
                    .jti(jti)
                    .deviceId(jwtUtil.getDeviceId(token))
                    .authorities(List.of(new SimpleGrantedAuthority(user.getRole().name())))
                    .build();

            UsernamePasswordAuthenticationToken authenticationToken = new UsernamePasswordAuthenticationToken(
                    userDetails, null, userDetails.getAuthorities());
            authenticationToken.setDetails(new WebAuthenticationDetails(request));

            SecurityContextHolder.getContext().setAuthentication(authenticationToken);
        }

        filterChain.doFilter(request, response);
    }
}
