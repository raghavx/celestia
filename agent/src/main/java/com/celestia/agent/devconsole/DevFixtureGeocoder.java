package com.celestia.agent.devconsole;

import com.celestia.geo.place.FixtureGeocoder;
import com.celestia.geo.place.Geocoder;
import com.celestia.geo.place.PlaceCandidate;
import com.celestia.geo.place.QueryNormalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A handful of real places, for driving onboarding without a provider key.
 *
 * <p><b>Why this exists.</b> Onboarding's fourth question is the birth place, and
 * without a geocoder key the lookup reports itself unavailable — correctly, and
 * the flow says so (FR-016e). But that makes the flow a dead end four messages
 * in, so there would be no way to see confirmation, completion, a cast chart or a
 * correction without buying a key first.
 *
 * <p><b>It is not a substitute for the real adapter and must never be mistaken
 * for one.</b> It knows about twelve places. Anything else returns no match —
 * which is the honest answer from a fixture and the same answer the real provider
 * gives for a town it cannot find, so the no-match branch is testable too.
 * {@code OpenCageGeocoderLiveIT} remains the only thing that can prove SC-001,
 * SC-014 and SC-016.
 *
 * <p><b>Coordinates are real</b>, to one or two decimal places, so a chart cast
 * through this is accurate to roughly a town's width — the same caveat SPEC-012's
 * eval run carried when its coordinates were typed in by hand. Good enough to
 * exercise the path; not good enough to judge a reading on.
 *
 * <p>{@code Nashik} deliberately returns <b>two</b> candidates, because
 * disambiguation is a branch of the flow that otherwise never runs locally.
 */
public final class DevFixtureGeocoder {

    private DevFixtureGeocoder() {}

    private static final String SOURCE = "dev-fixture";

    public static Geocoder create() {
        Map<String, List<PlaceCandidate>> byQuery = new LinkedHashMap<>();
        put(byQuery, "pune", candidate("pune", "Pune", "Maharashtra", 18.5204, 73.8567));
        put(byQuery, "mumbai", candidate("mumbai", "Mumbai", "Maharashtra", 19.0760, 72.8777));
        put(byQuery, "bombay", candidate("mumbai", "Mumbai", "Maharashtra", 19.0760, 72.8777));
        put(byQuery, "delhi", candidate("delhi", "Delhi", "Delhi", 28.6139, 77.2090));
        put(byQuery, "new delhi", candidate("delhi", "New Delhi", "Delhi", 28.6139, 77.2090));
        put(byQuery, "bengaluru", candidate("bengaluru", "Bengaluru", "Karnataka", 12.9716, 77.5946));
        put(byQuery, "bangalore", candidate("bengaluru", "Bengaluru", "Karnataka", 12.9716, 77.5946));
        put(byQuery, "chennai", candidate("chennai", "Chennai", "Tamil Nadu", 13.0827, 80.2707));
        put(byQuery, "kolkata", candidate("kolkata", "Kolkata", "West Bengal", 22.5726, 88.3639));
        put(byQuery, "hyderabad", candidate("hyderabad", "Hyderabad", "Telangana", 17.3850, 78.4867));
        put(byQuery, "ghazipur", candidate("ghazipur", "Ghazipur", "Uttar Pradesh", 25.5800, 83.5800));
        put(byQuery, "varanasi", candidate("varanasi", "Varanasi", "Uttar Pradesh", 25.3176, 82.9739));
        put(byQuery, "london", candidate("london", "London", "England", 51.5072, -0.1276));

        // Two real places with one name, so the disambiguation branch is reachable.
        put(byQuery, "nashik",
                candidate("nashik", "Nashik", "Maharashtra", 19.9975, 73.7898),
                candidate("nashik-road", "Nashik Road", "Maharashtra", 19.9450, 73.8400));

        return new FixtureGeocoder(byQuery);
    }

    /** The places this fixture knows, for the console to show the tester. */
    public static List<String> knownPlaces() {
        return List.of("Pune", "Mumbai", "Delhi", "Bengaluru", "Chennai", "Kolkata",
                "Hyderabad", "Ghazipur", "Varanasi", "Nashik (two matches)", "London");
    }

    /** Keyed on the normalised query, which is what {@code FixtureGeocoder} looks up. */
    private static void put(Map<String, List<PlaceCandidate>> into, String query, PlaceCandidate... candidates) {
        into.put(QueryNormalizer.normalize(query), new ArrayList<>(List.of(candidates)));
    }

    private static PlaceCandidate candidate(String id, String name, String region, double lat, double lon) {
        String country = "England".equals(region) ? "United Kingdom" : "India";
        return new PlaceCandidate(
                SOURCE + ":" + id,
                name + ", " + region + ", " + country,
                country,
                region,
                lat,
                lon,
                SOURCE);
    }
}
