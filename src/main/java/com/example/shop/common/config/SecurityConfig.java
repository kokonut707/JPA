package com.example.shop.common.config;

import com.example.shop.common.exception.ErrorCode;
import com.example.shop.member.domain.Role;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.example.shop.auth.service.JwtTokenService;

@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                // 세션과 쿠키를 쓰지 않는 토큰 방식이라 CSRF 보호가 필요 없다
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // 가입, 로그인, 상품 조회, 헬스 체크는 로그인 없이 누구나 쓸 수 있다
                        .requestMatchers(HttpMethod.POST, "/api/members", "/api/auth/login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/health", "/api/products", "/api/products/*").permitAll()
                        // 관리자 전용: 출고·배송 완료, 상품 등록·수정·숨김
                        .requestMatchers("/api/admin/**").hasRole(Role.ADMIN.name())
                        .requestMatchers(HttpMethod.POST, "/api/products").hasRole(Role.ADMIN.name())
                        .requestMatchers(HttpMethod.PUT, "/api/products/*").hasRole(Role.ADMIN.name())
                        .requestMatchers(HttpMethod.DELETE, "/api/products/*").hasRole(Role.ADMIN.name())
                        // 나머지는 로그인한 회원만 쓸 수 있다 (새 API를 추가해도 기본적으로 막힌다)
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint(authenticationEntryPoint())
                        .accessDeniedHandler(accessDeniedHandler()))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(authenticationEntryPoint())
                        .accessDeniedHandler(accessDeniedHandler()));
        return http.build();
    }

    // 토큰의 role 클레임(USER/ADMIN)을 ROLE_USER/ROLE_ADMIN 권한으로 바꾼다
    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            String role = jwt.getClaimAsString(JwtTokenService.ROLE_CLAIM);
            return role == null
                    ? List.of()
                    : List.of(new SimpleGrantedAuthority("ROLE_" + role));
        });
        return converter;
    }

    // 토큰이 없거나 잘못됐거나 만료됐을 때: 401
    private AuthenticationEntryPoint authenticationEntryPoint() {
        return (request, response, e) -> writeError(response, ErrorCode.UNAUTHORIZED);
    }

    // 로그인은 했지만 권한이 부족할 때(예: USER가 관리자 API 호출): 403
    private AccessDeniedHandler accessDeniedHandler() {
        return (request, response, e) -> writeError(response, ErrorCode.FORBIDDEN);
    }

    // 다른 API 응답과 같은 ApiResponse 형식({success, data, message})으로 쓴다
    private void writeError(HttpServletResponse response, ErrorCode errorCode) throws IOException {
        response.setStatus(errorCode.getStatus());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(
                "{\"success\":false,\"data\":null,\"message\":\"" + errorCode.getMessage() + "\"}");
    }
}
