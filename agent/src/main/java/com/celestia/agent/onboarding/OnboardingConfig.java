package com.celestia.agent.onboarding;

import com.celestia.agent.devconsole.DevFixtureGeocoder;
import com.celestia.agent.persistence.store.JpaGeocodeCache;
import com.celestia.geo.BirthMomentResolver;
import com.celestia.geo.place.CachingGeocoder;
import com.celestia.geo.place.Geocoder;
import com.celestia.geo.time.TimeZoneResolver;
import com.celestia.geo.time.TimeshapeTimeZoneResolver;
import com.celestia.geocoding.opencage.OpenCageGeocoder;
import com.celestia.geocoding.opencage.OpenCageProperties;
import com.celestia.guardrail.OutputStage;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Onboarding's beans (SPEC-017 T055).
 *
 * <p><b>The cache sits in front of the provider</b>, exactly as SPEC-007
 * specified: a hit costs no provider call, including after a restart, and a
 * coordinate query short-circuits before either (FR-016d). That is what makes a
 * paid lookup affordable — cost grows with distinct places, not with users — and
 * it is also what stops an unentitled stranger running up a bill by repeating one
 * answer.
 *
 * <p><b>No provider type is named outside {@code geo-opencage}</b> except here, at
 * the one binding site (FR-016b, Constitution IX). Swapping providers is a change
 * to this file and a dependency, not to any caller.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(OnboardingProperties.class)
public class OnboardingConfig {

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(OnboardingConfig.class);

    /** Offline lat/lon → IANA zone (ADR-0014); the resolver stays behind the port. */
    @Bean
    TimeZoneResolver timeZoneResolver() {
        return new TimeshapeTimeZoneResolver();
    }

    @Bean
    BirthMomentResolver birthMomentResolver(TimeZoneResolver zones) {
        return new BirthMomentResolver(zones);
    }

    /**
     * The live binding, behind the durable cache.
     *
     * <p>A blank key is legal and means unconfigured: a clone with no credentials
     * still builds, starts and tests green. The adapter then reports itself
     * unavailable, which the flow reports as "could not look up" — distinguishable
     * from a town that does not exist (FR-016e).
     */
    @Bean
    Geocoder geocoder(
            JpaGeocodeCache cache,
            @Value("${celestia.geocoder.base-url}") String baseUrl,
            @Value("${celestia.geocoder.api-key:}") String apiKey,
            @Value("${celestia.geocoder.timeout:PT5S}") Duration timeout,
            @Value("${celestia.geocoder.max-candidates:5}") int maxCandidates,
            @Value("${celestia.dev-console.enabled:false}") boolean devConsole) {
        OpenCageProperties properties = new OpenCageProperties(baseUrl, apiKey, timeout, maxCandidates);

        // A dozen real places, so onboarding can be driven to completion locally
        // without buying a key first. Both conditions are required: the dev
        // console is off by default, so a deployment always gets the real adapter
        // and an unconfigured key there still reports itself unavailable.
        //
        // NOT cached: a fixture candidate written into geocode_cache would be
        // served later from a run that does have a key, which is how a dev
        // shortcut becomes a wrong chart nobody can explain.
        if (!properties.isConfigured() && devConsole) {
            log.warn("NO GEOCODER KEY and the dev console is on — using a FIXTURE geocoder that "
                    + "knows {} places. Charts cast this way are accurate to about a town's width. "
                    + "Set CELESTIA_GEOCODER_API_KEY for the real lookup.",
                    DevFixtureGeocoder.knownPlaces().size());
            return DevFixtureGeocoder.create();
        }
        return new CachingGeocoder(new OpenCageGeocoder(properties), cache);
    }

    /**
     * The output stage, for the support line on an onboarding reply (FR-032a).
     *
     * <p>A separate instance from the answering path's is harmless — it is
     * stateless and loads bundled data — and the alternative would be reaching
     * into {@code llm/}, which the no-model ArchUnit rule forbids this package from
     * doing.
     */
    @Bean
    OutputStage onboardingOutputStage() {
        return OutputStage.bundled();
    }
}
