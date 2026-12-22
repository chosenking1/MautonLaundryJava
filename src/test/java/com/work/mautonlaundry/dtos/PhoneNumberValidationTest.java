package com.work.mautonlaundry.dtos;

import com.work.mautonlaundry.dtos.requests.userrequests.UpdateUserProfileRequest;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The phone rule used to be "7-15 digits", so a number too short to call got
 * through registration (tester feedback, Oct 2026). Pinned on the profile
 * request; registration uses the same PhoneNumbers constant.
 */
class PhoneNumberValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    private boolean accepts(String phone) {
        UpdateUserProfileRequest r = new UpdateUserProfileRequest();
        r.setPhoneNumber(phone);
        return validator.validate(r).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"08012345678", "07012345678", "09012345678", "+2348012345678", "2348012345678"})
    void acceptsNigerianMobileNumbers(String phone) {
        assertThat(accepts(phone)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "0801234567",      // 10 digits
            "1234567",         // the old minimum
            "080123456789",    // 12 digits
            "18012345678",     // no leading 0
            "06012345678",     // not a mobile prefix
            "+234801234567",   // +234 with one digit short
            "+44801234567"     // not Nigerian
    })
    void rejectsShortLongOrForeignNumbers(String phone) {
        assertThat(accepts(phone)).isFalse();
    }
}
