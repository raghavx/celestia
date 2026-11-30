package com.celestia.agent.onboarding;

import static com.celestia.agent.onboarding.OnboardingFixtures.USER;
import static com.celestia.agent.onboarding.OnboardingFixtures.replyText;
import static org.assertj.core.api.Assertions.assertThat;

import com.celestia.channel.whatsapp.OutboundMessage.InteractiveListMessage;
import com.celestia.channel.whatsapp.OutboundMessage.ListRow;
import com.celestia.geo.place.Geocoder;
import com.celestia.guardrail.SelfHarmSignal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The place becomes one real location, chosen by the user (SPEC-017 T045, T046 —
 * FR-017, FR-018, FR-016e, SC-007).
 */
class PlaceDisambiguationTest {

    private FakeOnboardingStore store;
    private CodedOnboardingFlow flow;

    private void start(Geocoder geocoder) {
        store = new FakeOnboardingStore();
        flow = OnboardingFixtures.flow(store, geocoder);
        say("hi");
        say("yes");
        say("Raghvendra");
        say("12 august 1990");
        say("4:30 am");
    }

    private OnboardingStep say(String text) {
        return flow.advance(USER, OnboardingInput.text(text), SelfHarmSignal.NONE);
    }

    // ---- T045 ------------------------------------------------------------

    @Test
    @DisplayName("SC-007: several candidates are offered and NOTHING is auto-chosen")
    void nothingIsAutoChosen() {
        start(OnboardingFixtures.geocoder());

        OnboardingStep step = say("Nashik");

        assertThat(step.after()).isEqualTo(OnboardingState.AWAITING_PLACE_CHOICE);
        // The decisive assertion: no candidate has been picked on the user's behalf.
        assertThat(store.draft(USER.id()).chosenCandidateId()).isEmpty();
        assertThat(store.draft(USER.id()).candidates()).hasSize(2);
    }

    @Test
    @DisplayName("the offered list carries a \"none of these\" row, so an unlisted town is not a dead end")
    void noneOfTheseIsAlwaysOffered() {
        start(OnboardingFixtures.geocoder());

        OnboardingStep step = say("Nashik");

        assertThat(step.reply()).isInstanceOf(InteractiveListMessage.class);
        InteractiveListMessage list = (InteractiveListMessage) step.reply();
        List<ListRow> rows = list.sections().getFirst().rows();
        assertThat(rows).hasSize(3);
        assertThat(rows.getLast().id()).isEqualTo(OnboardingMessages.PLACE_CHOICE_NONE_ID);
    }

    @Test
    @DisplayName("the list stays inside the channel's ten-row limit")
    void withinTheChannelLimit() {
        start(OnboardingFixtures.geocoder());

        InteractiveListMessage list = (InteractiveListMessage) say("Nashik").reply();

        int rows = list.sections().stream().mapToInt(s -> s.rows().size()).sum();
        assertThat(rows).isLessThanOrEqualTo(10);
    }

    @Test
    @DisplayName("FR-017: an id we did not offer is re-asked, never guessed")
    void unofferedSelectionIsReasked() {
        start(OnboardingFixtures.geocoder());
        say("Nashik");

        OnboardingStep step =
                flow.advance(USER, OnboardingInput.selection("opencage:not-offered"), SelfHarmSignal.NONE);

        assertThat(step.advanced()).isFalse();
        assertThat(replyText(step)).isEqualTo(OnboardingMessages.PLACE_CHOICE_REASK);
        assertThat(store.draft(USER.id()).chosenCandidateId()).isEmpty();
    }

    @Test
    @DisplayName("FR-018: a name matching nothing asks for a nearby larger town and does not advance")
    void noMatchAsksForANearbyTown() {
        start(OnboardingFixtures.emptyGeocoder());

        OnboardingStep step = say("Somewhereville");

        assertThat(step.advanced()).isFalse();
        assertThat(replyText(step)).isEqualTo(OnboardingMessages.BIRTH_PLACE_NO_MATCH);
    }

    @Test
    @DisplayName("FR-019: typing the name again works — the list is an affordance, not a requirement")
    void typingInsteadOfTappingWorks() {
        start(OnboardingFixtures.geocoder());
        say("Nashik");

        OnboardingStep step = say("Pune");

        assertThat(step.after()).isEqualTo(OnboardingState.AWAITING_CONFIRMATION);
        assertThat(store.draft(USER.id()).chosenCandidate()).contains(OnboardingFixtures.PUNE);
    }

    // ---- T046: unavailable is not "no match" -----------------------------

    @Test
    @DisplayName("FR-016e: a lookup failure is NOT reported as a town that does not exist")
    void unavailableIsNotNoMatch() {
        start(OnboardingFixtures.unavailableGeocoder());

        OnboardingStep step = say("Pune");

        assertThat(replyText(step)).isEqualTo(OnboardingMessages.BIRTH_PLACE_LOOKUP_UNAVAILABLE);
        // The two sentences are different, and that is the point: a system that
        // conflated them would tell a user their town does not exist when in fact
        // nobody paid the bill.
        assertThat(replyText(step)).isNotEqualTo(OnboardingMessages.BIRTH_PLACE_NO_MATCH);
        assertThat(replyText(step)).contains("problem at my end");
    }

    @Test
    @DisplayName("FR-016e: a lookup failure retains every answer already given")
    void unavailableRetainsTheDraft() {
        start(OnboardingFixtures.unavailableGeocoder());

        OnboardingStep step = say("Pune");

        assertThat(step.advanced()).isFalse();
        assertThat(store.draft(USER.id()).name()).contains("Raghvendra");
        assertThat(store.draft(USER.id()).birthDate()).isPresent();
        assertThat(store.draft(USER.id()).birthTimeKnown()).contains(true);
    }
}
