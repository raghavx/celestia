package com.celestia.agent.onboarding;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.celestia.agent.entitlement.EntitlementDecision;
import com.celestia.agent.entitlement.EntitlementService;
import com.celestia.agent.persistence.store.AppUserRef;
import com.celestia.agent.persistence.store.BirthDataStore;
import com.celestia.agent.persistence.store.ChartCacheService;
import com.celestia.agent.persistence.store.UserAccountService;
import com.celestia.geo.BirthMomentResolver;
import com.celestia.geo.place.FixtureGeocoder;
import com.celestia.geo.place.GeocodeResult;
import com.celestia.geo.place.Geocoder;
import com.celestia.geo.place.PlaceCandidate;
import com.celestia.geo.place.PlaceQuery;
import com.celestia.geo.time.TimeshapeTimeZoneResolver;
import com.celestia.guardrail.OutputStage;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

/** Shared doubles for the onboarding tests (SPEC-017). */
public final class OnboardingFixtures {

    public static final AppUserRef USER = new AppUserRef(7L, "+919000000001", true);

    /** 2026-11-30, so every date assertion has a fixed "today". */
    public static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-30T09:00:00Z"), ZoneOffset.UTC);

    public static final PlaceCandidate PUNE =
            new PlaceCandidate("fixture:pune", "Pune", "India", "Maharashtra", 18.5204, 73.8567, "fixture");

    public static final PlaceCandidate NASHIK =
            new PlaceCandidate("fixture:nashik", "Nashik", "India", "Maharashtra", 19.9975, 73.7898, "fixture");

    private OnboardingFixtures() {}

    /** One place for "pune", two for "nashik" — so both branches of US4 are reachable. */
    public static Geocoder geocoder() {
        return new FixtureGeocoder(Map.of(
                "pune", List.of(PUNE),
                "nashik", List.of(NASHIK, PUNE)));
    }

    /** A geocoder that is reachable but knows nothing. */
    public static Geocoder emptyGeocoder() {
        return new FixtureGeocoder(Map.of());
    }

    /** A geocoder that cannot be reached at all — FR-016e's other failure. */
    public static Geocoder unavailableGeocoder() {
        return query -> {
            throw new IllegalStateException("the geocoder was unreachable or timed out");
        };
    }

    public static CodedOnboardingFlow flow(FakeOnboardingStore store, Geocoder geocoder) {
        return flow(store, geocoder, mock(BirthDataStore.class), mock(ChartCacheService.class));
    }

    public static CodedOnboardingFlow flow(
            FakeOnboardingStore store, Geocoder geocoder, BirthDataStore births, ChartCacheService charts) {
        return flow(store, geocoder, births, charts, mock(UserAccountService.class), false);
    }

    /**
     * The full set of doubles. {@code entitled} drives FR-023's two completion
     * messages, and the {@link UserAccountService} is handed in so a test can
     * verify that a confirmed "forget me" calls {@code forget} — the one
     * implementation of the hard delete.
     */
    public static CodedOnboardingFlow flow(
            FakeOnboardingStore store,
            Geocoder geocoder,
            BirthDataStore births,
            ChartCacheService charts,
            UserAccountService accounts,
            boolean entitled) {
        EntitlementService entitlement = mock(EntitlementService.class);
        when(entitlement.check(any()))
                .thenReturn(entitled
                        ? EntitlementDecision.OWNER_ALLOW_LIST
                        : EntitlementDecision.DENIED_NOT_LISTED);
        return new CodedOnboardingFlow(
                store,
                accounts,
                births,
                charts,
                geocoder,
                new BirthMomentResolver(new TimeshapeTimeZoneResolver()),
                OutputStage.bundled(),
                entitlement,
                new OnboardingProperties(5, 120),
                CLOCK);
    }

    /** The text of a step's reply, whatever shape the message took. */
    public static String replyText(OnboardingStep step) {
        return switch (step.reply()) {
            case com.celestia.channel.whatsapp.OutboundMessage.TextMessage t -> t.body();
            case com.celestia.channel.whatsapp.OutboundMessage.InteractiveListMessage l -> l.bodyText();
            case com.celestia.channel.whatsapp.OutboundMessage.TemplateMessage t -> t.templateKey();
        };
    }
}
