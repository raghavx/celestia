package com.celestia.ephemeris;

import java.util.List;

/**
 * The nine KP grahas, listed in Vimshottari dasha order starting from Ketu, each
 * carrying its dasha-year weight.
 *
 * <p>These same nine bodies are the Vimshottari lords, so this enum is also the
 * basis of the sub-lord partition of every nakshatra (see
 * {@code com.celestia.core.dasha.VimshottariPartition}). The ordering and the
 * year weights are the standard KP tables; the total is 120 years.
 */
public enum Graha {
    KETU(7),
    VENUS(20),
    SUN(6),
    MOON(10),
    MARS(7),
    RAHU(18),
    JUPITER(16),
    SATURN(19),
    MERCURY(17);

    /** Total years in one full Vimshottari cycle. */
    public static final int CYCLE_YEARS = 120;

    private final int years;

    Graha(int years) {
        this.years = years;
    }

    /** This graha's Vimshottari dasha length, in years. */
    public int years() {
        return years;
    }

    /** The next graha in Vimshottari order; wraps {@code MERCURY -> KETU}. */
    public Graha next() {
        Graha[] all = values();
        return all[(ordinal() + 1) % all.length];
    }

    /** The nine grahas in Vimshottari order, starting from Ketu. */
    public static List<Graha> vimshottariOrder() {
        return List.of(values());
    }

    /**
     * Whether this body's apparent motion ever reverses.
     *
     * <p>Three classes, and the distinction is astronomical rather than
     * astrological:
     *
     * <ul>
     *   <li><b>The luminaries</b> ({@link #SUN}, {@link #MOON}) never retrograde.
     *       Geocentric apparent motion of either is always direct; there is no
     *       configuration in which one appears to move backwards.
     *   <li><b>The nodes</b> ({@link #RAHU}, {@link #KETU}) are <em>always</em>
     *       retrograde. The lunar node regresses continuously, about 0.0529° a
     *       day.
     *   <li><b>The five star planets</b> turn retrograde periodically, which is
     *       the only motion reversal that is an <em>event</em> in a chart.
     * </ul>
     *
     * <p><b>Why this lives on the body rather than at the point of use.</b> Only
     * the third class has a retrogradation worth remarking on: a flag that is
     * false for all time, or true for all time, carries no information about any
     * particular chart. Callers that attach meaning to retrogradation — KP treats
     * a retrograde cusp sub lord or star lord as weakening or delaying the result
     * — must ask this first, or they report a permanent fact as if it were a
     * finding.
     *
     * @return true only for Mercury, Venus, Mars, Jupiter and Saturn
     */
    public boolean retrogradationIsAnEvent() {
        return switch (this) {
            case SUN, MOON, RAHU, KETU -> false;
            case MERCURY, VENUS, MARS, JUPITER, SATURN -> true;
        };
    }
}
