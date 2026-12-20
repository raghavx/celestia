package com.celestia.agent.llm.tools;

import static org.assertj.core.api.Assertions.assertThat;

import com.celestia.agent.llm.TurnFixtures;
import com.celestia.core.chart.NatalChart;
import com.celestia.ephemeris.Graha;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What the model is told about retrogradation.
 *
 * <p><b>Why this is asserted at the tool boundary and not only in {@code core}.</b>
 * The evaluator's caveat and this tool are two independent paths to the same
 * claim, and the defect reached a reply through <em>both</em>. The system prompt
 * tells the model that a retrograde sub lord or star lord weakens or delays the
 * result, so a {@code retrograde: true} on a node in the chart view is enough on
 * its own — the model needs no caveat flag to reach the wrong conclusion, and did
 * not have one when it wrote "Rahu is retrograde and so is Ketu, the star lord,
 * which weakens and delays the matter".
 *
 * <p>A fix in one place and not the other would have looked complete and left the
 * reply unchanged.
 */
class RetrogradeReportedToModelTest {

    private static final List<String> NEVER_RETROGRADE =
            List.of(Graha.SUN.name(), Graha.MOON.name(), Graha.RAHU.name(), Graha.KETU.name());

    private static EngineTools.ChartView chartView() {
        NatalChart chart = TurnFixtures.bundle().chart();
        return EngineTools.chartViewOf(chart);
    }

    @Test
    @DisplayName("the model is never told a node or a luminary is retrograde")
    void nodesAndLuminariesAreNeverReportedRetrograde() {
        List<EngineTools.PlanetView> reported = chartView().planets().stream()
                .filter(p -> NEVER_RETROGRADE.contains(p.planet()))
                .toList();

        assertThat(reported).as("all four bodies present in the chart view").hasSize(4);
        assertThat(reported)
                .as("a body whose retrogradation is permanent or impossible must not be flagged")
                .allSatisfy(p -> assertThat(p.retrograde())
                        .as("%s reported retrograde to the model", p.planet())
                        .isFalse());
    }

    @Test
    @DisplayName("every graha still reaches the model, with its real sign, star and house")
    void theChartViewIsOtherwiseUnchanged() {
        // The fix must suppress one boolean, not a body. Rahu and Ketu are lords
        // of a quarter of the zodiac between them; losing them from the view would
        // be a far worse defect than the one being fixed.
        assertThat(chartView().planets()).hasSize(Graha.values().length);
        assertThat(chartView().planets())
                .allSatisfy(p -> {
                    assertThat(p.sign()).isNotBlank();
                    assertThat(p.star()).isNotBlank();
                    assertThat(p.starLord()).isNotBlank();
                    assertThat(p.bhava()).isBetween(1, 12);
                });
    }

    @Test
    @DisplayName("Graha agrees with the tool about which bodies can be an exception")
    void grahaAndTheToolAgree() {
        // One source of truth. If Graha ever changes its mind, this fails rather
        // than the two drifting into disagreement.
        for (Graha graha : Graha.values()) {
            boolean exceptional = NEVER_RETROGRADE.contains(graha.name());
            assertThat(graha.retrogradationIsAnEvent())
                    .as("%s", graha)
                    .isEqualTo(!exceptional);
        }
    }
}
