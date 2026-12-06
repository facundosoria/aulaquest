package ar.edu.utn.frc.tup.p4.configs;

import lombok.NoArgsConstructor;

/**
 * Service scopes Mercado accepts on the routes a service may call. A scope is
 * what a service token holds ({@code X-Service-Scopes}); it is declared next to
 * the permission of the person in {@code @RequirePermission(serviceScopes)},
 * and never inferred from the permission code (authz starter 0.2.0).
 */
@NoArgsConstructor(access = lombok.AccessLevel.PRIVATE)
public final class MarketServiceScopes {

    /**
     * The only scope {@code market-service} offers in the platform registry
     * ({@code offers: market.catalog.read}). No client holds it yet, so today
     * no service is allowed on the routes that declare it.
     */
    public static final String CATALOG_READ = "market.catalog.read";

    /**
     * Read the robot skins a student owns, for Roadmap when it checks an
     * equip request.
     */
    public static final String ROBOT_SKINS_READ = "market.robot-skins.read";
}
