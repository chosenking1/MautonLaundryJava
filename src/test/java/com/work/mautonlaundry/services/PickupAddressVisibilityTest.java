package com.work.mautonlaundry.services;

import com.work.mautonlaundry.data.model.AppUser;
import com.work.mautonlaundry.data.model.Role;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The privacy policy tells customers that laundry partners get their order
 * details but not their address. Both booking response paths (detail and list)
 * go through this one rule.
 */
class PickupAddressVisibilityTest {

    @ParameterizedTest
    @CsvSource({
            "USER, true",
            "ADMIN, true",
            "DELIVERY_AGENT, true",
            "LAUNDRY_AGENT, false"
    })
    void onlyLaundryPartnersAreDeniedTheAddress(String roleName, boolean expected) {
        Role role = new Role();
        role.setName(roleName);
        AppUser caller = new AppUser();
        caller.setRole(role);

        assertThat(BookingService.maySeePickupAddress(caller)).isEqualTo(expected);
    }
}
