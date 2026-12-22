package com.bankati.user.service;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.bankati.user.domain.User;
import com.bankati.user.dto.ChangePasswordRequest;
import com.bankati.user.dto.LoginRequest;
import com.bankati.user.dto.LoginResponse;
import com.bankati.user.exception.AccountBlockedException;
import com.bankati.user.exception.InvalidCredentialsException;
import com.bankati.user.exception.InvalidPasswordChangeException;
import com.bankati.user.repository.UserRepository;

import com.bankati.user.security.JwtService;

/**
 * Vérification des identifiants et changement de mot de passe.
 *
 * CFL-32 : la connexion émet désormais un JWT signé.
 */
@Service
@Transactional(readOnly = true)
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional(noRollbackFor = InvalidCredentialsException.class)
    public LoginResponse login(LoginRequest request) {

        User user = userRepository.findByPhoneNumberForUpdate(request.phoneNumber())
                .orElseThrow(InvalidCredentialsException::new);

        // Mot de passe incorrect
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {

            user.registerFailedLogin();

            log.info("Échec de connexion id={} tentatives={}",
                    user.getId(), user.getFailedLoginAttempts());

            throw new InvalidCredentialsException();
        }

        // Vérifier si le compte est bloqué
        if (user.isBlocked()) {
            throw new AccountBlockedException();
        }

        // Connexion réussie : remise à zéro du compteur
        user.resetFailedLogins();

        // userId dans le MDC le temps de ce log uniquement : sinon il reste sur le thread
        // et apparaît dans les logs de la requête suivante (pool de threads Tomcat)
        MDC.put("userId", user.getId().toString());
        try {
            log.info("Connexion réussie role={}", user.getRole());
        } finally {
            MDC.remove("userId");
        }

        String token = jwtService.generateToken(user.getId(), user.getRole(), user.isMustChangePassword());

        return new LoginResponse(
                user.getId(),
                user.getRole(),
                user.isMustChangePassword(),
                token);
    }

    @Transactional
    public void changePassword(UUID userId, ChangePasswordRequest request) {
        User user = userRepository.findById(userId).orElseThrow(InvalidCredentialsException::new);

        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }
        if (request.currentPassword().equals(request.newPassword())) {
            throw new InvalidPasswordChangeException("Le nouveau mot de passe doit être différent de l'actuel");
        }

        user.changePassword(passwordEncoder.encode(request.newPassword()));
        log.info("Mot de passe changé id={}", userId);
    }
}
