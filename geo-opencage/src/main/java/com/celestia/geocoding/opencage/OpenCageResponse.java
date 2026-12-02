package com.celestia.geocoding.opencage;

import com.celestia.geo.place.PlaceCandidate;
import tools.jackson.databind.JsonNode;

/**
 * The provider's wire shape (SPEC-017 T049).
 *
 * <p><b>Package-private so it cannot escape.</b> Nothing outside this module
 * names a provider type, which is what makes swapping providers a dependency
 * change rather than an edit to every caller (FR-016b, Constitution IX).
 */
final class OpenCageResponse {

    private OpenCageResponse() {}

    /** One result, reduced to what {@code geo}'s candidate needs. */
    record Result(String id, String displayName, String country, String adminRegion, double lat, double lon) {

        /**
         * Reads one result, or null when it carries no usable location.
         *
         * <p>Null rather than an exception: one unusable result among several must
         * not lose the others, and a response with no usable results at all is an
         * empty candidate list — which is a legitimate answer.
         */
        static Result from(JsonNode node) {
            JsonNode geometry = node.path("geometry");
            if (!geometry.has("lat") || !geometry.has("lng")) {
                return null;
            }
            double lat = geometry.path("lat").asDouble();
            double lon = geometry.path("lng").asDouble();

            JsonNode components = node.path("components");
            String formatted = node.path("formatted").asString("");
            String country = components.path("country").asString("");
            String region = firstNonBlank(
                    components.path("state").asString(""),
                    components.path("province").asString(""),
                    components.path("region").asString(""),
                    components.path("county").asString(""));
            String label = formatted.isBlank() ? bestName(components) : formatted;
            if (label.isBlank()) {
                return null;
            }

            // A stable id for the candidate. The provider's own ids are not stable
            // across requests, so it is derived from the location itself — which is
            // also what makes a tapped row resolvable against a stored list.
            String id = String.format(java.util.Locale.ROOT, "opencage:%.5f,%.5f", lat, lon);
            return new Result(id, label, country, region, lat, lon);
        }

        PlaceCandidate toCandidate(String source) {
            return new PlaceCandidate(id, displayName, country, adminRegion, lat, lon, source);
        }

        private static String bestName(JsonNode components) {
            return firstNonBlank(
                    components.path("city").asString(""),
                    components.path("town").asString(""),
                    components.path("village").asString(""),
                    components.path("municipality").asString(""),
                    components.path("county").asString(""),
                    components.path("state").asString(""));
        }

        private static String firstNonBlank(String... values) {
            for (String v : values) {
                if (v != null && !v.isBlank()) {
                    return v;
                }
            }
            return "";
        }
    }
}
