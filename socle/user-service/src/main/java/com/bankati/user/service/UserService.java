package com.bankati.user.service;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.bankati.user.domain.Role;
import com.bankati.user.domain.User;
import com.bankati.user.domain.UserStatus;
import com.bankati.user.dto.CreateUserRequest;
import com.bankati.user.dto.CreatedUserResponse;
import com.bankati.user.dto.UserResponse;
import com.bankati.user.exception.DuplicateUserException;
import com.bankati.user.exception.ForbiddenOperationException;
import com.bankati.user.exception.UserNotFoundException;
import com.bankati.user.mapper.UserMapper;
import com.bankati.user.repository.UserRepository;
import com.bankati.user.security.AuthenticatedUser;

/**
 * Gestion des utilisateurs.
 *
 * Règles de création :
 * <ul>
 *   <li>un ADMIN peut créer des ADMIN, des AGENT et des CLIENT ;</li>
 *   <li>un AGENT peut créer uniquement des CLIENT ;</li>
 *   <li>un CLIENT ou un MERCHANT ne peut créer personne (bloqué dans le contrôleur et le service).</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private static final int MIN_SEARCH_LENGTH = 3;
    private static final int MAX_SEARCH_RESULTS = 20;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final TemporaryPasswordGenerator passwordGenerator;
    private final UserMapper mapper;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                       TemporaryPasswordGenerator passwordGenerator, UserMapper mapper) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.passwordGenerator = passwordGenerator;
        this.mapper = mapper;
    }

    @Transactional
    public CreatedUserResponse createUser(CreateUserRequest request, AuthenticatedUser creator) {
        checkCreationAllowed(creator.role(), request.role());

        if (userRepository.existsByPhoneNumber(request.phoneNumber())) {
            throw new DuplicateUserException("numéro de téléphone");
        }
        if (userRepository.existsByNationalId(request.nationalId())) {
            throw new DuplicateUserException("numéro de CIN");
        }

        String temporaryPassword = passwordGenerator.generate();
        User user = User.create(
                request.phoneNumber(),
                request.firstName(),
                request.lastName(),
                request.email(),
                request.nationalId(),
                request.role(),
                passwordEncoder.encode(temporaryPassword),
                creator.id());
        userRepository.save(user);

        // Jamais de mot de passe ni de CIN dans les logs
        log.info("Utilisateur créé id={} role={} par={}", user.getId(), user.getRole(), creator.id());
        return new CreatedUserResponse(mapper.toResponse(user), temporaryPassword);
    }

    /** Un rôle ou un statut absent (null) ne filtre pas. */
    public Page<UserResponse> findAll(String search, Role role, UserStatus status, Pageable pageable) {
        return userRepository.search(
                likePattern(search),
                role == null ? EnumSet.allOf(Role.class) : EnumSet.of(role),
                status == null ? EnumSet.allOf(UserStatus.class) : EnumSet.of(status),
                pageable).map(mapper::toResponse);
    }

    /**
     * Recherche de clients au guichet, par nom ou téléphone. Trois caractères au moins et résultats
     * limités : un agent retrouve un client, il ne parcourt pas tout le fichier de la banque.
     */
    public List<UserResponse> searchClients(String search) {
        String pattern = likePattern(search);
        // Les deux « % » ajoutés autour ne comptent pas
        if (pattern.length() - 2 < MIN_SEARCH_LENGTH) {
            return List.of();
        }
        return userRepository.search(pattern, EnumSet.of(Role.CLIENT), EnumSet.allOf(UserStatus.class),
                        PageRequest.of(0, MAX_SEARCH_RESULTS, Sort.by("lastName", "firstName")))
                .map(mapper::toResponse)
                .getContent();
    }

    /** « % » et « _ » sont des jokers en SQL : retirés de la saisie, comme les espaces d'un numéro de téléphone. */
    private static String likePattern(String search) {
        String text = search == null ? "" : search.replaceAll("[%_\\\\]", "").strip().toLowerCase(Locale.ROOT);
        return "%" + (text.matches("[0-9 ]+") ? text.replace(" ", "") : text) + "%";
    }

    public UserResponse findById(UUID id) {
        return mapper.toResponse(getUser(id));
    }

    @Transactional
    public UserResponse block(UUID id, AuthenticatedUser admin) {
        if (id.equals(admin.id())) {
            throw new ForbiddenOperationException("Un administrateur ne peut pas bloquer son propre compte");
        }
        User user = getUser(id);
        user.block();
        log.info("Utilisateur bloqué id={} par={}", id, admin.id());
        return mapper.toResponse(user);
    }

    @Transactional
    public UserResponse unblock(UUID id, AuthenticatedUser admin) {
        User user = getUser(id);
        user.unblock();
        log.info("Utilisateur débloqué id={} par={}", id, admin.id());
        return mapper.toResponse(user);
    }

    /**
     * Mot de passe oublié. Les sessions ouvertes s'arrêtent : l'ancien jeton est refusé tant que le provisoire
     * n'est pas changé. Un compte bloqué le reste, le débloquer est une décision à part.
     */
    @Transactional
    public CreatedUserResponse resetPassword(UUID id, AuthenticatedUser admin) {
        if (id.equals(admin.id())) {
            throw new ForbiddenOperationException("Un administrateur change son propre mot de passe à la connexion");
        }
        User user = getUser(id);
        String temporaryPassword = passwordGenerator.generate();
        user.resetPassword(passwordEncoder.encode(temporaryPassword));
        log.info("Mot de passe réinitialisé id={} par={}", id, admin.id());
        return new CreatedUserResponse(mapper.toResponse(user), temporaryPassword);
    }

    User getUser(UUID id) {
        return userRepository.findById(id).orElseThrow(() -> new UserNotFoundException(id));
    }

    private void checkCreationAllowed(Role creatorRole, Role requestedRole) {

        if (creatorRole == Role.CLIENT) {
            throw new ForbiddenOperationException(
                    "Un client ne peut créer aucun utilisateur"
            );
        }

        if (creatorRole == Role.MERCHANT) {
            throw new ForbiddenOperationException(
                    "Un commerçant ne peut créer aucun utilisateur"
            );
        }

        if (creatorRole == Role.AGENT && requestedRole != Role.CLIENT) {
            throw new ForbiddenOperationException(
                    "Un agent ne peut créer que des clients"
            );
        }
    }
}
