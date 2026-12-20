package com.celestia.core.toolkit;

import static org.assertj.core.api.Assertions.assertThat;

import com.celestia.core.chart.NatalChart;
import com.celestia.core.chart.NatalChartFactory;
import com.celestia.core.golden.GoldenChart;
import com.celestia.core.judgement.SignificatorTable;
import com.celestia.ephemeris.BirthData;
import com.celestia.ephemeris.Graha;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * How much of a reading the node defect touched, measured rather than estimated.
 *
 * <p>Kept as a test rather than discarded after the fix, because the number is the
 * argument: a caveat that fired on a quarter of all house flags is not a cosmetic
 * wording problem, and anyone reviewing the change should be able to see the scale
 * without re-deriving it.
 *
 * <p>It also guards the fix from the other direction. If some later change makes
 * the nodes' flags meaningful again — or silences a star planet's — the count
 * moves and this fails.
 */
class RetrogradeBlastRadiusTest {

    @Test
    @DisplayName("on the golden charts, the raw flag over-reported and the KP flag does not")
    void theNodeDefectTouchedAQuarterOfAllFlags() {
        PromiseEvaluator evaluator = new PromiseEvaluator(KpToolkit.bundled());
        int rawTotal = 0;
        int kpTotal = 0;
        List<String> spurious = new ArrayList<>();

        NatalChartFactory factory = new NatalChartFactory(
                new com.celestia.ephemeris.swisseph.SwissEphemerisPositionProvider(),
                new com.celestia.ephemeris.swisseph.SwissEphemerisHouseProvider());
        for (GoldenChart golden : GoldenChart.loadAll()) {
            NatalChart chart = factory.cast(
                    new BirthData(golden.instant(), golden.latitude(), golden.longitude()));
            SignificatorTable table = SignificatorTable.of(chart);
            for (int house = 1; house <= 12; house++) {
                HousePromise promise = evaluator.evaluateHouse(chart, table, house, false);
                for (Graha lord : List.of(promise.cuspSubLord(), promise.starLord())) {
                    boolean raw = chart.position(lord).retrograde();
                    boolean kp = lord.retrogradationIsAnEvent() && raw;
                    if (raw) {
                        rawTotal++;
                    }
                    if (kp) {
                        kpTotal++;
                    }
                    if (raw && !kp) {
                        spurious.add(golden.id() + " h" + house + " " + lord);
                    }
                }
            }
        }

        // Every spurious flag is a node: the luminaries never retrograde, so they
        // contributed nothing even before the fix. That matters for the report —
        // the Sun and Moon were a latent hazard, the nodes an active defect.
        assertThat(spurious)
                .as("spurious flags, all of which must be Rahu or Ketu")
                .allSatisfy(s -> assertThat(s).containsAnyOf("RAHU", "KETU"));

        assertThat(rawTotal)
                .as("the raw flag over-reports: %d of them were spurious (%s)", spurious.size(), spurious)
                .isGreaterThan(kpTotal);

        // Pinned so the scale stays visible in the diff rather than living only in
        // a commit message. Three golden charts, twelve houses, two lords each =
        // 72 flags; 25 of them were spurious, better than one in three.
        assertThat(spurious).as("spurious caveats across the golden charts").hasSize(25);
        assertThat(rawTotal - kpTotal).isEqualTo(25);
    }
}
