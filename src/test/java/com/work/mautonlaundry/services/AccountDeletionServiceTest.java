package com.work.mautonlaundry.services;

import com.work.mautonlaundry.data.model.AccountDeletionRequest;
import com.work.mautonlaundry.data.model.Address;
import com.work.mautonlaundry.data.model.AppUser;
import com.work.mautonlaundry.data.model.Role;
import com.work.mautonlaundry.data.repository.AccountDeletionRequestRepository;
import com.work.mautonlaundry.data.repository.AddressRepository;
import com.work.mautonlaundry.data.repository.BookingRepository;
import com.work.mautonlaundry.data.repository.UserRepository;
import com.work.mautonlaundry.data.repository.VerificationTokenRepository;
import com.work.mautonlaundry.exceptions.ConflictException;
import com.work.mautonlaundry.util.TokenGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pins the promises the privacy policy and the deletion emails make: deletion
 * needs the password, waits out the grace period, is cancelled by logging in,
 * never strands an order in progress, and really removes personal details.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AccountDeletionServiceTest {

    @Mock private AccountDeletionRequestRepository requestRepository;
    @Mock private UserRepository userRepository;
    @Mock private BookingRepository bookingRepository;
    @Mock private AddressRepository addressRepository;
    @Mock private VerificationTokenRepository tokenRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private TokenGenerator tokenGenerator;
    @Mock private EmailService emailService;
    @Mock private CacheManager cacheManager;
    @Mock private Cache usersCache;

    private AccountDeletionService service;
    private AppUser customer;

    @BeforeEach
    void setUp() {
        service = new AccountDeletionService(requestRepository, userRepository, bookingRepository,
                addressRepository, tokenRepository, passwordEncoder, tokenGenerator, emailService,
                cacheManager, 30);
        customer = user("u-1", "Ada@Example.com", "USER");
        when(passwordEncoder.matches("right", "hash")).thenReturn(true);
        when(requestRepository.findPendingForUser(anyString())).thenReturn(Optional.empty());
        when(requestRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(cacheManager.getCache("users")).thenReturn(usersCache);
        when(tokenGenerator.generateSecureToken()).thenReturn("random");
        when(passwordEncoder.encode("random")).thenReturn("scrambled");
    }

    private static AppUser user(String id, String email, String roleName) {
        Role role = new Role();
        role.setName(roleName);
        AppUser u = new AppUser();
        u.setId(id);
        u.setEmail(email);
        u.setPassword("hash");
        u.setFull_name("Ada Obi");
        u.setPhone_number("08012345678");
        u.setRole(role);
        return u;
    }

    @Test
    void schedulesThirtyDaysOutAndTellsTheCustomer() {
        AccountDeletionRequest r = service.requestForUser(customer, "right");

        assertThat(r.getScheduledFor()).isAfter(LocalDateTime.now().plusDays(29));
        assertThat(r.getSource()).isEqualTo(AccountDeletionRequest.Source.APP);
        verify(emailService).sendAccountDeletionScheduled(eq("Ada@Example.com"), eq("Ada"), anyString());
    }

    @Test
    void aWrongPasswordSchedulesNothing() {
        assertThatThrownBy(() -> service.requestForUser(customer, "wrong"))
                .isInstanceOf(IllegalArgumentException.class);
        verify(requestRepository, never()).save(any());
    }

    @Test
    void theWebPageGivesOneAnswerForUnknownEmailAndWrongPassword() {
        when(userRepository.findUserByEmail("nobody@example.com")).thenReturn(Optional.empty());
        when(userRepository.findUserByEmail("Ada@Example.com")).thenReturn(Optional.of(customer));

        assertThatThrownBy(() -> service.requestWithCredentials("nobody@example.com", "right"))
                .hasMessage("Email or password is incorrect.");
        assertThatThrownBy(() -> service.requestWithCredentials("Ada@Example.com", "wrong"))
                .hasMessage("Email or password is incorrect.");
    }

    @Test
    void anOrderInProgressBlocksTheRequest() {
        when(bookingRepository.existsByUserAndDeletedFalseAndStatusNotIn(customer, AccountDeletionService.FINISHED))
                .thenReturn(true);

        assertThatThrownBy(() -> service.requestForUser(customer, "right"))
                .isInstanceOf(ConflictException.class);
        verify(requestRepository, never()).save(any());
    }

    @Test
    void agentAccountsAreNotSelfServe() {
        AppUser rider = user("u-2", "rider@example.com", "DELIVERY_AGENT");

        assertThatThrownBy(() -> service.requestForUser(rider, "right"))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void loggingInCancelsAPendingRequest() {
        AccountDeletionRequest pending = new AccountDeletionRequest();
        pending.setUser(customer);
        when(requestRepository.findPendingForUser("u-1")).thenReturn(Optional.of(pending));

        assertThat(service.cancelOnLogin(customer)).isTrue();

        assertThat(pending.getCancelledAt()).isNotNull();
        verify(emailService).sendAccountDeletionCancelled("Ada@Example.com", "Ada");
    }

    @Test
    void completionRemovesEveryPersonalField() {
        AccountDeletionRequest due = dueRequest();
        Address home = new Address();
        home.setStreet("12 Admiralty Way");
        home.setCity("Lekki");
        home.setLatitude(6.43);
        home.setLongitude(3.47);
        when(addressRepository.findByUser(customer)).thenReturn(List.of(home));

        service.complete(7L);

        assertThat(customer.getFull_name()).isEqualTo("Deleted user");
        assertThat(customer.getEmail()).isEqualTo("deleted-u-1@deleted.invalid");
        assertThat(customer.getPhone_number()).isNull();
        assertThat(customer.getPassword()).isEqualTo("scrambled");
        assertThat(customer.getDeleted()).isTrue();
        assertThat(home.getStreet()).isEqualTo("Removed");
        assertThat(home.getCity()).isNull();
        assertThat(home.getLatitude()).isNull();
        assertThat(home.getLongitude()).isNull();
        assertThat(due.getCompletedAt()).isNotNull();
        verify(tokenRepository).deleteByUserId("u-1");
        verify(usersCache).evict("ada@example.com");
        verify(emailService).sendAccountDeleted("Ada@Example.com", "Ada");
    }

    @Test
    void completionWaitsIfAnOrderAppeared() {
        AccountDeletionRequest due = dueRequest();
        when(bookingRepository.existsByUserAndDeletedFalseAndStatusNotIn(customer, AccountDeletionService.FINISHED))
                .thenReturn(true);

        service.complete(7L);

        assertThat(due.getCompletedAt()).isNull();
        assertThat(customer.getEmail()).isEqualTo("Ada@Example.com");
    }

    @Test
    void aCancelledRequestIsNeverCompleted() {
        AccountDeletionRequest due = dueRequest();
        due.setCancelledAt(LocalDateTime.now());

        service.complete(7L);

        assertThat(customer.getFull_name()).isEqualTo("Ada Obi");
    }

    private AccountDeletionRequest dueRequest() {
        AccountDeletionRequest due = new AccountDeletionRequest();
        due.setId(7L);
        due.setUser(customer);
        due.setScheduledFor(LocalDateTime.now().minusMinutes(1));
        when(requestRepository.findById(7L)).thenReturn(Optional.of(due));
        return due;
    }
}
