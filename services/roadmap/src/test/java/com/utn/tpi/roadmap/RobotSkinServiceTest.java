package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.market.MarketRobotSkinsClient;
import com.utn.tpi.roadmap.clients.market.MarketRobotSkinsUnavailableException;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.models.RobotSkin;
import com.utn.tpi.roadmap.services.RobotSkinService;
import com.utn.tpi.roadmap.services.StudentAvatarService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Reglas de equipado de la skin del robot, con Market y el avatar simulados. */
@ExtendWith(MockitoExtension.class)
class RobotSkinServiceTest {

    private final UUID studentId = UUID.randomUUID();

    @Mock
    private StudentAvatarService avatars;

    @Mock
    private MarketRobotSkinsClient market;

    private RobotSkinService service;

    @BeforeEach
    void setUp() {
        service = new RobotSkinService(avatars, market);
    }

    @Test
    void theBlueOneIsEquippedWithoutAskingMarket() {
        assertThat(service.equip(studentId, "ROBOT_SKIN_BLUE")).isEqualTo(RobotSkin.BLUE);

        verifyNoInteractions(market);
        verify(avatars).writeRobotVariant(studentId, "A");
    }

    @ParameterizedTest
    @EnumSource(value = RobotSkin.class, names = {"RED", "SILVER", "GOLD"})
    void aPaidSkinIsEquippedWhenTheStudentOwnsIt(RobotSkin skin) {
        when(market.ownedBy(studentId)).thenReturn(Set.of(skin));

        assertThat(service.equip(studentId, skin.skinId())).isEqualTo(skin);

        verify(avatars).writeRobotVariant(studentId, skin.toVariant());
    }

    @ParameterizedTest
    @EnumSource(value = RobotSkin.class, names = {"RED", "SILVER", "GOLD"})
    void aPaidSkinWithoutOwnershipAnswers403AndWritesNothing(RobotSkin skin) {
        when(market.ownedBy(studentId)).thenReturn(Set.of());

        assertThatThrownBy(() -> service.equip(studentId, skin.skinId()))
                .isInstanceOfSatisfying(ApiException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(error.getMessageKey()).isEqualTo("robot-skin-not-owned");
                });
        verify(avatars, never()).writeRobotVariant(org.mockito.ArgumentMatchers.any(), anyString());
    }

    @Test
    void ownershipOfAnotherSkinDoesNotUnlockTheRequestedOne() {
        when(market.ownedBy(studentId)).thenReturn(Set.of(RobotSkin.RED));

        assertThatThrownBy(() -> service.equip(studentId, "ROBOT_SKIN_GOLD"))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void anUnknownSkinAnswers400WithoutAskingMarket() {
        assertThatThrownBy(() -> service.equip(studentId, "ROBOT_SKIN_PLATINUM"))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verifyNoInteractions(market);
        verify(avatars, never()).writeRobotVariant(org.mockito.ArgumentMatchers.any(), anyString());
    }

    @Test
    void marketDownAnswers503AndWritesNothing() {
        when(market.ownedBy(studentId)).thenThrow(new MarketRobotSkinsUnavailableException(new IllegalStateException()));

        assertThatThrownBy(() -> service.equip(studentId, "ROBOT_SKIN_GOLD"))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        verify(avatars, never()).writeRobotVariant(org.mockito.ArgumentMatchers.any(), anyString());
    }

    @Test
    void theEquippedSkinFollowsTheStoredVariant() {
        when(avatars.robotVariantOf(studentId)).thenReturn("gold");

        assertThat(service.equippedOf(studentId)).isEqualTo(RobotSkin.GOLD);
    }

    @Test
    void withoutAvatarOrWithAnUnknownVariantTheEquippedSkinIsBlue() {
        when(avatars.robotVariantOf(studentId)).thenReturn(null, "platinum");

        assertThat(service.equippedOf(studentId)).isEqualTo(RobotSkin.BLUE);
        assertThat(service.equippedOf(studentId)).isEqualTo(RobotSkin.BLUE);
    }
}
