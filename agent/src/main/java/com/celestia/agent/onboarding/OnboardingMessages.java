package com.celestia.agent.onboarding;

import com.celestia.agent.onboarding.parse.Parsed;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;

/**
 * Every sentence onboarding sends (SPEC-017 T012). Product copy, in one file, so
 * the wording can be reviewed as wording.
 *
 * <p><b>Nothing here is generated</b> (FR-031). No model is on this path at all,
 * and these strings are the whole of what a user reads during onboarding.
 *
 * <p><b>SPEC-011 owns two things that must not be restated here</b>: the self-harm
 * support line and the advisory sentences are
 * {@code com.celestia.guardrail.FixedMessages}' and reach the user through the
 * output stage (FR-032a). Two copies of a guardrail's wording is one copy that can
 * drift.
 *
 * <p><b>The wording is unreviewed.</b> Every criterion in this feature is
 * mechanical, and none of them can say whether these are the right questions in
 * language someone's parent would follow. That reading is T073, and it is why
 * SC-003's "four minutes, eight messages" is a target rather than a measurement.
 */
public final class OnboardingMessages {

    // ---- consent ---------------------------------------------------------

    public static final String CONSENT_ASK =
            "Welcome to Celestia. I read Krishnamurti Paddhati astrology, and to do that "
                    + "I need your birth details — your name, and the date, time and place you were born.\n\n"
                    + "I'll keep them to cast and read your chart, and you can ask me to delete "
                    + "everything at any time by saying \"forget me\".\n\n"
                    + "Is that alright? Please reply \"yes\" or \"no\".";

    public static final String CONSENT_DECLINED =
            "That's completely fine — I won't ask for or keep any of your details.\n\n"
                    + "Without a birth chart there's no reading I can give you, so there's nothing "
                    + "further from me for now. If you change your mind, just say \"start\" and we'll begin.";

    public static final String CONSENT_REASK =
            "Sorry, I didn't catch that. May I collect and keep your birth details so I can "
                    + "read your chart? Please reply \"yes\" or \"no\".";

    // ---- the four questions ---------------------------------------------

    public static final String NAME_ASK = "Thank you. What name should I call you by?";

    public static final String BIRTH_DATE_ASK =
            "What date were you born? For example: 12 August 1990.";

    public static final String BIRTH_TIME_ASK =
            "What time were you born? For example: 4:30 am.\n\n"
                    + "If you don't know, just say \"I don't know\" — I can still read your chart, "
                    + "though some of what depends on the exact time will be less precise.";

    public static final String BIRTH_PLACE_ASK =
            "And where were you born? The town or city is enough — for example: Pune.";

    // ---- re-asks, by what went wrong ------------------------------------

    public static final String NAME_REASK = "I need something to call you by — what name should I use?";

    public static final String NAME_TOO_LONG =
            "That's longer than I can store. Could you give me a shorter name to call you by?";

    public static final String BIRTH_DATE_REASK =
            "I couldn't read that as a date. Could you write it like this: 12 August 1990?";

    public static final String BIRTH_DATE_OUT_OF_RANGE =
            "That date can't be a birth date — it's either in the future or further back than "
                    + "I can work with. Could you check it and send it again?";

    public static final String BIRTH_TIME_REASK =
            "I couldn't read that as a time. Could you write it like this: 4:30 am? "
                    + "Or say \"I don't know\" if you aren't sure.";

    public static final String BIRTH_TIME_OUT_OF_RANGE =
            "That isn't a time I recognise. Could you write it like this: 4:30 am?";

    public static final String BIRTH_PLACE_REASK =
            "I need a place name to find your birth coordinates. Which town or city were you born in?";

    public static final String BIRTH_PLACE_NO_MATCH =
            "I couldn't find that place. Could you give me a nearby larger town or city instead?";

    /** FR-016e: not "we couldn't find your town" — a different failure, a different sentence. */
    public static final String BIRTH_PLACE_LOOKUP_UNAVAILABLE =
            "I couldn't look that place up just now — that's a problem at my end, not with the "
                    + "place you gave me. Please send it again in a few minutes; I've kept everything "
                    + "else you've told me.";

    public static final String PLACE_CHOICE_HEADER = "Which one?";

    public static final String PLACE_CHOICE_BODY =
            "I found a few places with that name. Which were you born in?";

    public static final String PLACE_CHOICE_SECTION = "Places";

    /** The last row of the list, so a user whose town is not shown still has a way forward. */
    public static final String PLACE_CHOICE_NONE_ID = "none-of-these";

    public static final String PLACE_CHOICE_NONE_TITLE = "None of these";

    public static final String PLACE_CHOICE_NONE_DESCRIPTION = "Let me type a different place";

    public static final String PLACE_CHOICE_REASK =
            "I didn't recognise that choice. Please pick one of the places I listed, "
                    + "or type the name of a nearby larger town.";

    // ---- confirmation and completion ------------------------------------

    public static final String CONFIRM_REASK =
            "Please reply \"yes\" if those details are right, or \"no\" if you'd like to give them again.";

    public static final String CONFIRM_RESTART =
            "No problem — let's go through them again.";

    /**
     * Completion for someone who may <b>not</b> yet be answered. <b>Says plainly
     * that answering is a separate gate</b> (FR-023): the first onboarded stranger
     * must not read silence as a fault.
     */
    public static final String COMPLETED_NOT_ENTITLED =
            "Your chart is cast — thank you.\n\n"
                    + "Celestia isn't open for readings just yet, so I can't answer questions "
                    + "about it today. Your details are saved and your chart is ready, and I'll "
                    + "let you know as soon as readings open.\n\n"
                    + "If you'd like to change a detail, just tell me — for example "
                    + "\"change my birth time\". To remove everything, say \"forget me\".";

    /**
     * Completion for someone who <b>may</b> be answered.
     *
     * <p><b>Why FR-023 needs two messages, not one.</b> The requirement is that a
     * user is told "what they can and cannot yet do" — so a single message cannot
     * serve both, and the one that said "Celestia isn't open for readings just
     * yet" was simply <b>false</b> for an allow-listed user, who could ask a
     * question in their very next message and get a full reading. Found by driving
     * the flow rather than by reading it.
     */
    public static final String COMPLETED_ENTITLED =
            "Your chart is cast — thank you.\n\n"
                    + "You can ask me about it now. Try something like \"what does my chart say "
                    + "about my career?\" or \"when will I get married?\".\n\n"
                    + "If you'd like to change a detail, just tell me — for example "
                    + "\"change my birth time\". To remove everything, say \"forget me\".";

    /** Which completion message this user should see (FR-023). */
    public static String completed(boolean entitled) {
        return entitled ? COMPLETED_ENTITLED : COMPLETED_NOT_ENTITLED;
    }

    public static final String ALREADY_ONBOARDED =
            "I already have your birth details. Celestia isn't open for readings yet — "
                    + "I'll let you know when it is.\n\n"
                    + "If something needs correcting, tell me which detail, for example "
                    + "\"change my birth time\".";

    // ---- edits -----------------------------------------------------------

    public static final String EDIT_WHICH_FIELD =
            "Which detail would you like to change — your name, your birth date, "
                    + "your birth time, or your birth place?";

    public static final String EDIT_CONFIRM_REASK =
            "Please reply \"yes\" to save that change, or \"no\" to leave it as it was.";

    public static final String EDIT_ABANDONED =
            "Left as it was. Nothing has changed.";

    public static final String EDIT_SAVED =
            "Saved, and I've recast your chart with the corrected detail.";

    // ---- forget me (Constitution VII) ------------------------------------

    /**
     * Read back before deleting. <b>Names what goes</b>, so an explicit yes is
     * informed rather than reflexive — and because nothing can undo it.
     */
    public static final String FORGET_CONFIRM_ASK =
            "That will permanently delete everything I hold about you — your name, your birth "
                    + "details, your chart, and any questions you have asked me. It cannot be undone.\n\n"
                    + "Are you sure? Please reply \"yes\" to delete, or \"no\" to keep your details.";

    public static final String FORGET_CONFIRM_REASK =
            "Please reply \"yes\" to permanently delete everything I hold about you, "
                    + "or \"no\" to keep it.";

    public static final String FORGET_DONE =
            "Done — everything I held about you has been deleted.\n\n"
                    + "If you ever want a reading in future, just message me and we will start "
                    + "again from the beginning.";

    public static final String FORGET_CANCELLED =
            "Nothing has been deleted — your details are as they were.";

    // ---- faults ----------------------------------------------------------

    public static final String SOMETHING_WENT_WRONG =
            "Something went wrong at my end just now. Please send that again in a few minutes — "
                    + "I've kept everything you've told me so far.";

    private OnboardingMessages() {}

    // ---- composed text ---------------------------------------------------

    /** Reads back everything collected, for the explicit confirmation of FR-021. */
    public static String confirmAsk(String name, LocalDate date, LocalTime time, boolean timeKnown, String place) {
        return "Let me read that back:\n\n"
                + "• Name: " + name + "\n"
                + "• Born: " + renderDate(date) + "\n"
                + "• Time: " + (timeKnown ? renderTime(time) : "not known") + "\n"
                + "• Place: " + place + "\n\n"
                + "Is all of that right? Please reply \"yes\" or \"no\".";
    }

    /** Asks which of two readings was meant (FR-013). Never picks one. */
    public static String whichDidYouMean(List<String> options) {
        StringBuilder sb = new StringBuilder("That could mean two different things, "
                + "and for a chart the difference matters. Which did you mean?\n");
        for (String option : options) {
            sb.append("\n• ").append(option);
        }
        return sb.toString();
    }

    /** Which field a correction is re-asking (FR-025). */
    public static String editAsk(com.celestia.agent.onboarding.parse.EditRequestParser.Field field) {
        return switch (field) {
            case NAME -> NAME_ASK;
            case BIRTH_DATE -> BIRTH_DATE_ASK;
            case BIRTH_TIME -> BIRTH_TIME_ASK;
            case BIRTH_PLACE -> BIRTH_PLACE_ASK;
        };
    }

    /** The re-ask for a date, chosen by what was wrong with the answer. */
    public static String dateReask(Parsed.Ask<LocalDate> ask) {
        return switch (ask.reason()) {
            case AMBIGUOUS -> whichDidYouMean(ask.options());
            case OUT_OF_RANGE -> BIRTH_DATE_OUT_OF_RANGE;
            case BLANK, UNPARSEABLE -> BIRTH_DATE_REASK;
        };
    }

    public static String renderDate(LocalDate d) {
        return d.getDayOfMonth() + " " + d.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH)
                + " " + d.getYear();
    }

    public static String renderTime(LocalTime t) {
        return String.format(Locale.ENGLISH, "%02d:%02d", t.getHour(), t.getMinute());
    }
}
