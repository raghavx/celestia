package com.celestia.ephemeris;

import static org.assertj.core.api.Assertions.assertThat;

import com.celestia.ephemeris.swisseph.SwissEphemerisPositionProvider;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Which grahas may be retrograde, and which may never be.
 *
 * <p><b>Why a whole class for one boolean.</b> Retrogradation is not decoration:
 * the toolkit reports a retrograde cusp sub lord or star lord as <em>weakening or
 * delaying</em> the result (SPEC-010 {@code agent-tools.md} obligation 4), so a
 * graha wrongly called retrograde turns a clean promise into a qualified one in
 * every reading that touches it. {@link PositionProviderTest} checked the Sun on
 * a single date; a sampling bug hides easily behind one date, so this walks
 * decades.
 *
 * <h2>The three classes of body</h2>
 *
 * <ul>
 *   <li><b>Sun and Moon never retrograde.</b> Geocentric apparent motion of the
 *       two luminaries is always direct — there is no configuration in which
 *       either appears to move backwards against the zodiac.
 *   <li><b>Mercury … Saturn may be either.</b> The five star planets go retrograde
 *       periodically, and that is the retrogradation KP's weakening rule is
 *       <em>about</em>.
 *   <li><b>Rahu and Ketu are always retrograde.</b> The lunar node regresses
 *       continuously, about 0.0529° a day. This is their permanent natural state,
 *       not an event — which is exactly why reporting it as a caveat is wrong, and
 *       is the subject of {@code NodeRetrogradeCaveatTest} in {@code core}.
 * </ul>
 */
class RetrogradeTest {

    private final PositionProvider provider = new SwissEphemerisPositionProvider();

    /** Bodies whose apparent motion is direct at every instant. */
    private static final List<Graha> NEVER = List.of(Graha.SUN, Graha.MOON);

    /** Bodies that regress at every instant. */
    private static final List<Graha> ALWAYS = List.of(Graha.RAHU, Graha.KETU);

    /**
     * Instants across the supported range (ADR-0002: 1800–2100 at full accuracy),
     * stepped so the sample is not synchronised with any orbital period — 37 days
     * is coprime with the synodic cycles that drive retrogradation, so the walk
     * cannot land repeatedly on the same phase of one.
     */
    private static List<Instant> sample() {
        List<Instant> instants = new ArrayList<>();
        Instant t = Instant.parse("1900-01-01T00:00:00Z");
        Instant end = Instant.parse("2060-01-01T00:00:00Z");
        while (t.isBefore(end)) {
            instants.add(t);
            t = t.plus(37, ChronoUnit.DAYS);
        }
        return instants;
    }

    @ParameterizedTest
    @EnumSource(value = Graha.class, names = {"SUN", "MOON"})
    @DisplayName("the luminaries are never retrograde, on any date in the supported range")
    void luminariesAreNeverRetrograde(Graha graha) {
        List<String> offenders = new ArrayList<>();
        for (Instant t : sample()) {
            GrahaPosition p = provider.positions(t).position(graha);
            if (p.retrograde()) {
                offenders.add(t + " speed=" + p.speedPerDay());
            }
        }

        // Named rather than counted: if this ever fires, the dates are the
        // starting point for the investigation.
        assertThat(offenders)
                .as("%s reported retrograde on %d of %d sampled dates", graha, offenders.size(), sample().size())
                .isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = Graha.class, names = {"RAHU", "KETU"})
    @DisplayName("the nodes are ALWAYS retrograde — it is their permanent state, not an event")
    void nodesAreAlwaysRetrograde(Graha node) {
        List<String> direct = new ArrayList<>();
        for (Instant t : sample()) {
            GrahaPosition p = provider.positions(t).position(node);
            if (!p.retrograde()) {
                direct.add(t + " speed=" + p.speedPerDay());
            }
        }

        // This is the fact that makes the caveat meaningless for these two: a
        // flag that is true on every date carries no information about any chart.
        assertThat(direct)
                .as("%s reported direct on %d of %d sampled dates", node, direct.size(), sample().size())
                .isEmpty();
    }

    @Test
    @DisplayName("Ketu's speed is Rahu's — the nodes are one axis, and they regress together")
    void ketuSharesRahuSpeed() {
        for (Instant t : sample().subList(0, 40)) {
            EphemerisResult r = provider.positions(t);
            assertThat(r.position(Graha.KETU).speedPerDay())
                    .as("Ketu speed at %s", t)
                    .isEqualTo(r.position(Graha.RAHU).speedPerDay());
        }
    }

    @Test
    @DisplayName("the five star planets DO go retrograde — the rule has something real to describe")
    void starPlanetsDoGoRetrograde() {
        Map<Graha, Integer> retrogradeDays = new EnumMap<>(Graha.class);
        List<Graha> starPlanets =
                List.of(Graha.MERCURY, Graha.VENUS, Graha.MARS, Graha.JUPITER, Graha.SATURN);

        for (Instant t : sample()) {
            EphemerisResult r = provider.positions(t);
            for (Graha g : starPlanets) {
                if (r.position(g).retrograde()) {
                    retrogradeDays.merge(g, 1, Integer::sum);
                }
            }
        }

        // Each must be retrograde sometimes and direct sometimes. A planet that
        // never retrogrades, or always does, would mean the flag had stopped
        // tracking anything.
        for (Graha g : starPlanets) {
            assertThat(retrogradeDays.getOrDefault(g, 0))
                    .as("%s retrograde samples", g)
                    .isGreaterThan(0)
                    .isLessThan(sample().size());
        }
    }

    @Test
    @DisplayName("retrograde is exactly speedPerDay < 0, with no tolerance band")
    void retrogradeIsTheSignOfTheSpeed() {
        // Worth pinning: a station — the moment a planet turns — has a speed near
        // zero, and any epsilon introduced here would make the flag disagree with
        // its own definition.
        assertThat(new GrahaPosition(Graha.MERCURY, 10.0, 0.0, -0.0001, Accuracy.FULL).retrograde())
                .isTrue();
        assertThat(new GrahaPosition(Graha.MERCURY, 10.0, 0.0, 0.0, Accuracy.FULL).retrograde())
                .isFalse();
        assertThat(new GrahaPosition(Graha.MERCURY, 10.0, 0.0, 0.0001, Accuracy.FULL).retrograde())
                .isFalse();
    }
}
