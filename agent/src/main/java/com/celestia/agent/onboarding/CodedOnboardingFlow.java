package com.celestia.agent.onboarding;

import com.celestia.agent.onboarding.parse.BirthDateParser;
import com.celestia.agent.onboarding.parse.EditRequestParser;
import com.celestia.agent.onboarding.parse.ForgetRequestParser;
import com.celestia.agent.onboarding.parse.BirthTimeParser;
import com.celestia.agent.onboarding.parse.NameParser;
import com.celestia.agent.onboarding.parse.Parsed;
import com.celestia.agent.onboarding.parse.YesNoParser;
import com.celestia.agent.entitlement.EntitlementService;
import com.celestia.agent.persistence.store.AppUserRef;
import com.celestia.agent.persistence.store.BirthDataStore;
import com.celestia.agent.persistence.store.ChartCacheService;
import com.celestia.agent.persistence.store.OnboardingDraftStore;
import com.celestia.agent.persistence.store.StoredBirth;
import com.celestia.agent.persistence.store.UserAccountService;
import com.celestia.channel.whatsapp.OutboundMessage;
import com.celestia.channel.whatsapp.OutboundMessage.InteractiveListMessage;
import com.celestia.channel.whatsapp.OutboundMessage.ListRow;
import com.celestia.channel.whatsapp.OutboundMessage.ListSection;
import com.celestia.channel.whatsapp.OutboundMessage.TextMessage;
import com.celestia.core.toolkit.Sensitivity;
import com.celestia.geo.BirthMomentResolver;
import com.celestia.geo.ResolvedBirth;
import com.celestia.geo.place.GeocodeResult;
import com.celestia.geo.place.Geocoder;
import com.celestia.geo.place.PlaceCandidate;
import com.celestia.geo.place.PlaceQuery;
import com.celestia.guardrail.OutputRequest;
import com.celestia.guardrail.OutputStage;
import com.celestia.guardrail.SelfHarmSignal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * The onboarding state machine (SPEC-017, data-model.md's transition table).
 *
 * <p><b>A plain {@code switch}, no framework.</b> Constitution VI requires a
 * "coded finite-state machine with explicit validation and confirmation steps",
 * and twelve states with one linear path and two loops is what that reads like.
 * A library would add a dependency, a configuration DSL and a runtime graph to
 * express this, and the Governance clause puts the burden of proof on the
 * addition (research §2).
 *
 * <p><b>The next question is computed from {@code (state, validated answer)} and
 * nothing else</b> (FR-003). Two consequences are structural rather than
 * promised: a value reaches the draft only after validation admits it, so every
 * failed parse is a self-loop (FR-012); and resuming an abandoned flow is a
 * column read rather than a recovery procedure (FR-002, SC-008).
 *
 * <p><b>No chat model is reachable from here</b> (FR-033), and an ArchUnit rule
 * on this package makes that a build failure rather than a convention.
 */
@Service
public class CodedOnboardingFlow implements OnboardingFlow {

    private static final Logger log = LoggerFactory.getLogger(CodedOnboardingFlow.class);

    /** What the user types to reopen a declined onboarding (FR-007). */
    private static final List<String> RESTART_WORDS = List.of("start", "restart", "begin", "yes");

    private final OnboardingDraftStore store;
    private final UserAccountService accounts;
    private final BirthDataStore births;
    private final ChartCacheService charts;
    private final Geocoder geocoder;
    private final BirthMomentResolver birthMoments;
    private final OutputStage outputStage;
    private final EntitlementService entitlement;
    private final OnboardingProperties properties;
    private final Clock clock;

    private final NameParser names = new NameParser();
    private final BirthTimeParser times = new BirthTimeParser();
    private final YesNoParser yesNo = new YesNoParser();
    private final BirthDateParser dates;
    private final EditRequestParser edits = new EditRequestParser();
    private final ForgetRequestParser forgets = new ForgetRequestParser();

    @SuppressWarnings("java:S107") // one step reads the draft, resolves a place, writes a chart
    public CodedOnboardingFlow(
            OnboardingDraftStore store,
            UserAccountService accounts,
            BirthDataStore births,
            ChartCacheService charts,
            Geocoder geocoder,
            BirthMomentResolver birthMoments,
            OutputStage outputStage,
            EntitlementService entitlement,
            OnboardingProperties properties,
            Clock clock) {
        this.store = store;
        this.accounts = accounts;
        this.births = births;
        this.charts = charts;
        this.geocoder = geocoder;
        this.birthMoments = birthMoments;
        this.outputStage = outputStage;
        this.entitlement = entitlement;
        this.properties = properties;
        this.clock = clock;
        this.dates = new BirthDateParser(properties.maxAgeYears());
    }

    @Override
    public boolean applies(AppUserRef user, OnboardingInput input) {
        OnboardingState state = store.state(user.id());
        if (!state.isComplete()) {
            return true;
        }
        // Already onboarded. A correction is ours (FR-025), and so is a deletion
        // request — Constitution VII makes the hard delete a MUST, and the consent
        // message promises it in writing, so something has to listen for it.
        // Everything else is a question and belongs to the answering path.
        String text = textOf(input);
        return edits.looksLikeEditRequest(text) || forgets.isForgetRequest(text);
    }

    @Override
    public OnboardingStep advance(AppUserRef user, OnboardingInput input, SelfHarmSignal selfHarm) {
        OnboardingState before = store.state(user.id());

        // FR-032a. Someone in crisis halfway through being asked their birth time
        // is exactly who this obligation exists for, and answering them with
        // "which town were you born in?" is the defect SPEC-011's own review
        // caught once already. The support line comes from the output stage, so
        // the wording stays the guardrail's and is never restated here.
        if (selfHarm != SelfHarmSignal.NONE) {
            log.info("self-harm signal on an onboarding message — support line, no advance");
            return new OnboardingStep(
                    decorated(user, currentQuestion(user, before), selfHarm),
                    before,
                    before,
                    OnboardingStep.Completion.IN_PROGRESS);
        }

        // Before anything else, and from ANY state: a deletion request. It must
        // reach a half-finished onboarding as surely as a finished one (FR-028),
        // so it cannot live in one branch of the switch below.
        if (before != OnboardingState.AWAITING_DELETE_CONFIRMATION
                && forgets.isForgetRequest(textOf(input))) {
            return move(user, before, OnboardingState.AWAITING_DELETE_CONFIRMATION,
                    OnboardingMessages.FORGET_CONFIRM_ASK);
        }

        return switch (before) {
            case NEW -> askConsent(user, before);
            case AWAITING_CONSENT -> onConsent(user, before, input);
            case DECLINED -> onDeclined(user, before, input);
            case AWAITING_NAME -> onName(user, before, input);
            case AWAITING_BIRTH_DATE -> onBirthDate(user, before, input);
            case AWAITING_BIRTH_TIME -> onBirthTime(user, before, input);
            case AWAITING_BIRTH_PLACE -> onBirthPlace(user, before, input);
            case AWAITING_PLACE_CHOICE -> onPlaceChoice(user, before, input);
            case AWAITING_CONFIRMATION -> onConfirmation(user, before, input);
            case AWAITING_EDIT_VALUE -> onEditValue(user, before, input);
            case AWAITING_EDIT_CONFIRMATION -> onEditConfirmation(user, before, input);
            case AWAITING_DELETE_CONFIRMATION -> onDeleteConfirmation(user, before, input);
            // applies() is false here, so the handler never routes to us.
            // Reached only for a correction: applies() routes nothing else here.
            case ONBOARDED -> onEditRequest(user, before, input);
        };
    }

    // ---- consent (US2) ---------------------------------------------------

    private OnboardingStep askConsent(AppUserRef user, OnboardingState before) {
        return move(user, before, OnboardingState.AWAITING_CONSENT, OnboardingMessages.CONSENT_ASK);
    }

    private OnboardingStep onConsent(AppUserRef user, OnboardingState before, OnboardingInput input) {
        Parsed<YesNoParser.YesNo> answer = yesNo.parse(textOf(input));
        if (!(answer instanceof Parsed.Value<YesNoParser.YesNo>(YesNoParser.YesNo said))) {
            return stay(user, before, OnboardingMessages.CONSENT_REASK);
        }
        if (said == YesNoParser.YesNo.NO) {
            return new OnboardingStep(
                    text(user, OnboardingMessages.CONSENT_DECLINED),
                    before,
                    transition(user, OnboardingState.DECLINED),
                    OnboardingStep.Completion.DECLINED);
        }
        // FR-005/FR-008: recorded once, by the existing conditional update.
        accounts.recordConsent(user.id());
        // FR-006 made structural: until this call there is nowhere to put a birth
        // detail, so "nothing personal before permission" is not a check that
        // could be forgotten.
        store.createDraft(user.id());
        return move(user, before, OnboardingState.AWAITING_NAME, OnboardingMessages.NAME_ASK);
    }

    /** FR-007: not asked again unprompted, but able to resume when the user reopens it. */
    private OnboardingStep onDeclined(AppUserRef user, OnboardingState before, OnboardingInput input) {
        String said = textOf(input).trim().toLowerCase(java.util.Locale.ROOT);
        if (RESTART_WORDS.contains(said)) {
            return move(user, before, OnboardingState.AWAITING_CONSENT, OnboardingMessages.CONSENT_ASK);
        }
        return stay(user, before, OnboardingMessages.CONSENT_DECLINED);
    }

    // ---- the four questions (US1) ----------------------------------------

    private OnboardingStep onName(AppUserRef user, OnboardingState before, OnboardingInput input) {
        Parsed<String> parsed = names.parse(textOf(input));
        if (parsed instanceof Parsed.Ask<String>(Parsed.Reason reason, var ignored)) {
            return stay(user, before, reason == Parsed.Reason.OUT_OF_RANGE
                    ? OnboardingMessages.NAME_TOO_LONG
                    : OnboardingMessages.NAME_REASK);
        }
        store.putName(user.id(), parsed.asOptional().orElseThrow());
        return move(user, before, OnboardingState.AWAITING_BIRTH_DATE, OnboardingMessages.BIRTH_DATE_ASK);
    }

    private OnboardingStep onBirthDate(AppUserRef user, OnboardingState before, OnboardingInput input) {
        Parsed<LocalDate> parsed = dates.parse(textOf(input), today());
        if (parsed instanceof Parsed.Ask<LocalDate> ask) {
            return stay(user, before, OnboardingMessages.dateReask(ask));
        }
        store.putBirthDate(user.id(), parsed.asOptional().orElseThrow());
        return move(user, before, OnboardingState.AWAITING_BIRTH_TIME, OnboardingMessages.BIRTH_TIME_ASK);
    }

    private OnboardingStep onBirthTime(AppUserRef user, OnboardingState before, OnboardingInput input) {
        Parsed<BirthTimeParser.Answer> parsed = times.parse(textOf(input));
        if (parsed instanceof Parsed.Ask<BirthTimeParser.Answer>(Parsed.Reason reason, List<String> options)) {
            return stay(user, before, switch (reason) {
                case AMBIGUOUS -> OnboardingMessages.whichDidYouMean(options);
                case OUT_OF_RANGE -> OnboardingMessages.BIRTH_TIME_OUT_OF_RANGE;
                case BLANK, UNPARSEABLE -> OnboardingMessages.BIRTH_TIME_REASK;
            });
        }
        BirthTimeParser.Answer answer = parsed.asOptional().orElseThrow();
        // FR-014: an unknown time is recorded as unknown, never as a guess. The
        // store writes birth_time_known = false, which is what tells "asked and
        // unknown" from "not asked yet".
        store.putBirthTime(user.id(), answer.time().orElse(null));
        return move(user, before, OnboardingState.AWAITING_BIRTH_PLACE, OnboardingMessages.BIRTH_PLACE_ASK);
    }

    // ---- the place (US4) -------------------------------------------------

    private OnboardingStep onBirthPlace(AppUserRef user, OnboardingState before, OnboardingInput input) {
        String query = textOf(input).trim();
        if (query.isBlank()) {
            return stay(user, before, OnboardingMessages.BIRTH_PLACE_REASK);
        }

        List<PlaceCandidate> candidates;
        try {
            GeocodeResult result = geocoder.geocode(PlaceQuery.of(query));
            candidates = result.candidates();
        } catch (RuntimeException unavailable) {
            // FR-016e: a provider failure is NOT "we could not find your town".
            // The draft is retained, so the three answers already given survive.
            log.warn("place lookup unavailable for a query", unavailable);
            return stay(user, before, OnboardingMessages.BIRTH_PLACE_LOOKUP_UNAVAILABLE);
        }

        if (candidates.isEmpty()) {
            return stay(user, before, OnboardingMessages.BIRTH_PLACE_NO_MATCH);
        }

        List<PlaceCandidate> offered =
                candidates.stream().limit(properties.maxPlaceCandidates()).toList();
        store.putPlace(user.id(), query, offered);

        if (offered.size() == 1) {
            store.putChosenCandidate(user.id(), offered.getFirst().id());
            return move(user, before, OnboardingState.AWAITING_CONFIRMATION, confirmText(user));
        }
        // SC-007: several real places, so the user picks. We never choose the
        // best-ranked candidate on their behalf.
        return new OnboardingStep(
                placeChoiceList(user, offered),
                before,
                transition(user, OnboardingState.AWAITING_PLACE_CHOICE),
                OnboardingStep.Completion.IN_PROGRESS);
    }

    private OnboardingStep onPlaceChoice(AppUserRef user, OnboardingState before, OnboardingInput input) {
        CollectedDraft draft = store.draft(user.id());

        if (input instanceof OnboardingInput.Selection(String id)) {
            if (OnboardingMessages.PLACE_CHOICE_NONE_ID.equals(id)) {
                return move(user, before, OnboardingState.AWAITING_BIRTH_PLACE, OnboardingMessages.BIRTH_PLACE_REASK);
            }
            boolean offered = draft.candidates().stream().anyMatch(c -> c.id().equals(id));
            if (!offered) {
                // FR-017: an id we did not offer is re-asked, never guessed.
                return stay(user, before, OnboardingMessages.PLACE_CHOICE_REASK);
            }
            store.putChosenCandidate(user.id(), id);
            return move(user, before, OnboardingState.AWAITING_CONFIRMATION, confirmText(user));
        }

        // Typing the place name again instead of tapping is legitimate: the list is
        // an affordance, not a requirement (FR-019).
        return onBirthPlace(user, OnboardingState.AWAITING_BIRTH_PLACE, input);
    }

    // ---- confirmation and completion (US1) -------------------------------

    private OnboardingStep onConfirmation(AppUserRef user, OnboardingState before, OnboardingInput input) {
        Parsed<YesNoParser.YesNo> answer = yesNo.parse(textOf(input));
        if (!(answer instanceof Parsed.Value<YesNoParser.YesNo>(YesNoParser.YesNo said))) {
            // FR-021: confirmation is explicit. Silence and an unrelated message
            // are both "not yet", never consent.
            return stay(user, before, OnboardingMessages.CONFIRM_REASK);
        }
        if (said == YesNoParser.YesNo.NO) {
            return move(user, before, OnboardingState.AWAITING_NAME,
                    OnboardingMessages.CONFIRM_RESTART + "\n\n" + OnboardingMessages.NAME_ASK);
        }
        return complete(user, before);
    }

    /**
     * Writes the one {@code birth_data} row, computes the chart, drops the draft
     * (FR-022).
     *
     * <p><b>Idempotent</b> (FR-024): a second "yes" finds the state already
     * {@code ONBOARDED} — {@code applies()} is false by then, so the handler does
     * not route here at all — and a race that does arrive twice writes one row,
     * because {@code birth_data} has a unique key per user and the draft is gone.
     */
    private OnboardingStep complete(AppUserRef user, OnboardingState before) {
        CollectedDraft draft = store.draft(user.id());
        if (!draft.isComplete()) {
            log.warn("confirmation with an incomplete draft for user {} — asking again", user.id());
            return stay(user, before, OnboardingMessages.CONFIRM_REASK);
        }
        PlaceCandidate place = draft.chosenCandidate().orElseThrow();
        LocalTime time = draft.birthTime().orElse(null);
        ResolvedBirth resolved = birthMoments.resolve(place, draft.birthDate().orElseThrow(), time, null);

        births.save(user.id(), draft.name().orElseThrow(), draft.placeQuery().orElse(place.displayName()), resolved);
        // FR-036: the chart is computed here and nowhere earlier, so an onboarding
        // that never finishes costs no ephemeris work.
        charts.natalChart(user.id());
        store.deleteForUser(user.id());

        // FR-023: what they can and cannot YET do. One message cannot say both,
        // and the single one it used to send was false for an allow-listed user.
        boolean entitled = entitlement.check(user.phoneE164()).allowed();
        return new OnboardingStep(
                text(user, OnboardingMessages.completed(entitled)),
                before,
                transition(user, OnboardingState.ONBOARDED),
                OnboardingStep.Completion.COMPLETED);
    }

    // ---- edits (US5) -----------------------------------------------------

    /**
     * An onboarded user asking to change one detail (FR-025).
     *
     * <p>Only the named field is re-asked; the others are left exactly as they
     * were, which is the whole point of a correction. The draft row is recreated
     * for the duration, carrying which field is being changed.
     */
    private OnboardingStep onEditRequest(AppUserRef user, OnboardingState before, OnboardingInput input) {
        Parsed<EditRequestParser.Field> which = edits.parse(textOf(input));
        if (!(which instanceof Parsed.Value<EditRequestParser.Field>(EditRequestParser.Field field))) {
            // Two fields named at once, or none clearly — ask rather than guess.
            return stay(user, before, OnboardingMessages.EDIT_WHICH_FIELD);
        }
        store.createDraft(user.id());
        store.putEditingField(user.id(), field);
        return move(user, before, OnboardingState.AWAITING_EDIT_VALUE, OnboardingMessages.editAsk(field));
    }

    /** The new value for the one field being corrected. */
    private OnboardingStep onEditValue(AppUserRef user, OnboardingState before, OnboardingInput input) {
        EditRequestParser.Field field = store.draft(user.id()).editingField().orElse(null);
        if (field == null) {
            // No field recorded: ask which, rather than apply a change to nothing.
            return move(user, before, OnboardingState.ONBOARDED, OnboardingMessages.EDIT_WHICH_FIELD);
        }
        return switch (field) {
            case NAME -> editName(user, before, input);
            case BIRTH_DATE -> editDate(user, before, input);
            case BIRTH_TIME -> editTime(user, before, input);
            case BIRTH_PLACE -> editPlace(user, before, input);
        };
    }

    private OnboardingStep editName(AppUserRef user, OnboardingState before, OnboardingInput input) {
        Parsed<String> parsed = names.parse(textOf(input));
        if (parsed instanceof Parsed.Ask<String>(Parsed.Reason reason, var ignored)) {
            return stay(user, before, reason == Parsed.Reason.OUT_OF_RANGE
                    ? OnboardingMessages.NAME_TOO_LONG
                    : OnboardingMessages.NAME_REASK);
        }
        store.putName(user.id(), parsed.asOptional().orElseThrow());
        return move(user, before, OnboardingState.AWAITING_EDIT_CONFIRMATION, editConfirmText(user));
    }

    private OnboardingStep editDate(AppUserRef user, OnboardingState before, OnboardingInput input) {
        Parsed<LocalDate> parsed = dates.parse(textOf(input), today());
        if (parsed instanceof Parsed.Ask<LocalDate> ask) {
            return stay(user, before, OnboardingMessages.dateReask(ask));
        }
        store.putBirthDate(user.id(), parsed.asOptional().orElseThrow());
        return move(user, before, OnboardingState.AWAITING_EDIT_CONFIRMATION, editConfirmText(user));
    }

    private OnboardingStep editTime(AppUserRef user, OnboardingState before, OnboardingInput input) {
        Parsed<BirthTimeParser.Answer> parsed = times.parse(textOf(input));
        if (parsed instanceof Parsed.Ask<BirthTimeParser.Answer>(Parsed.Reason reason, List<String> options)) {
            return stay(user, before, switch (reason) {
                case AMBIGUOUS -> OnboardingMessages.whichDidYouMean(options);
                case OUT_OF_RANGE -> OnboardingMessages.BIRTH_TIME_OUT_OF_RANGE;
                case BLANK, UNPARSEABLE -> OnboardingMessages.BIRTH_TIME_REASK;
            });
        }
        store.putBirthTime(user.id(), parsed.asOptional().orElseThrow().time().orElse(null));
        return move(user, before, OnboardingState.AWAITING_EDIT_CONFIRMATION, editConfirmText(user));
    }

    private OnboardingStep editPlace(AppUserRef user, OnboardingState before, OnboardingInput input) {
        OnboardingStep resolved = onBirthPlace(user, OnboardingState.AWAITING_BIRTH_PLACE, input);
        if (resolved.after() == OnboardingState.AWAITING_CONFIRMATION) {
            // One candidate: straight to confirming the correction.
            return move(user, before, OnboardingState.AWAITING_EDIT_CONFIRMATION, editConfirmText(user));
        }
        if (resolved.after() == OnboardingState.AWAITING_PLACE_CHOICE) {
            // Several: offer them, and come back here when one is tapped.
            store.state(user.id(), OnboardingState.AWAITING_EDIT_VALUE);
            return new OnboardingStep(
                    resolved.reply(), before, OnboardingState.AWAITING_EDIT_VALUE,
                    OnboardingStep.Completion.IN_PROGRESS);
        }
        // A re-ask or a lookup failure: stay where we are.
        return stay(user, before, replyBody(resolved));
    }

    /**
     * Applies or abandons the correction (FR-026, FR-027).
     *
     * <p><b>An abandoned edit changes nothing</b>: a user who says no, or stops
     * replying, keeps exactly what they had. An abandoned correction must never
     * leave someone with less than before.
     */
    private OnboardingStep onEditConfirmation(AppUserRef user, OnboardingState before, OnboardingInput input) {
        Parsed<YesNoParser.YesNo> answer = yesNo.parse(textOf(input));
        if (!(answer instanceof Parsed.Value<YesNoParser.YesNo>(YesNoParser.YesNo said))) {
            return stay(user, before, OnboardingMessages.EDIT_CONFIRM_REASK);
        }
        if (said == YesNoParser.YesNo.NO) {
            store.deleteForUser(user.id());
            return move(user, before, OnboardingState.ONBOARDED, OnboardingMessages.EDIT_ABANDONED);
        }
        return applyEdit(user, before);
    }

    private OnboardingStep applyEdit(AppUserRef user, OnboardingState before) {
        CollectedDraft draft = store.draft(user.id());
        StoredBirth existing = births.load(user.id()).orElse(null);
        if (existing == null) {
            // Nothing to correct — treat it as a fresh onboarding rather than
            // writing a partial row.
            log.warn("edit confirmed with no birth_data for user {}", user.id());
            return move(user, before, OnboardingState.AWAITING_NAME, OnboardingMessages.NAME_ASK);
        }

        PlaceCandidate place = draft.chosenCandidate().orElseGet(() -> candidateOf(existing));
        LocalDate date = draft.birthDate().orElse(existing.resolved().localDateTime().toLocalDate());
        LocalTime time = draft.timeAnswered()
                ? draft.birthTime().orElse(null)
                : (existing.resolved().birthTimeKnown()
                        ? existing.resolved().localDateTime().toLocalTime()
                        : null);
        String name = draft.name().orElse(existing.name());
        String placeQuery = draft.placeQuery().orElse(existing.placeQuery());

        ResolvedBirth resolved = birthMoments.resolve(place, date, time, null);
        births.save(user.id(), name, placeQuery, resolved);
        // FR-026: invalidate rather than migrate. A stale chart served after a
        // corrected birth time is a wrong answer with a correct audit trail.
        charts.invalidate(user.id());
        charts.natalChart(user.id());
        store.deleteForUser(user.id());

        return move(user, before, OnboardingState.ONBOARDED, OnboardingMessages.EDIT_SAVED);
    }

    /** The stored birth as a candidate, for a correction that does not touch the place. */
    private static PlaceCandidate candidateOf(StoredBirth stored) {
        ResolvedBirth r = stored.resolved();
        return new PlaceCandidate(
                "stored:" + stored.placeQuery(),
                r.placeLabel(),
                r.country(),
                "",
                r.latitude(),
                r.longitude(),
                r.geocodeSource());
    }

    private String editConfirmText(AppUserRef user) {
        CollectedDraft draft = store.draft(user.id());
        StoredBirth existing = births.load(user.id()).orElse(null);
        String name = draft.name().orElse(existing == null ? "—" : existing.name());
        LocalDate date = draft.birthDate()
                .orElse(existing == null ? today() : existing.resolved().localDateTime().toLocalDate());
        boolean known = draft.timeAnswered()
                ? draft.birthTimeKnown().orElse(false)
                : existing != null && existing.resolved().birthTimeKnown();
        LocalTime time = draft.birthTime()
                .orElse(existing == null ? LocalTime.NOON : existing.resolved().localDateTime().toLocalTime());
        String place = draft.chosenCandidate()
                .map(PlaceCandidate::displayName)
                .orElse(existing == null ? "—" : existing.resolved().placeLabel());
        return OnboardingMessages.confirmAsk(name, date, time, known, place) + "\n\n"
                + OnboardingMessages.EDIT_CONFIRM_REASK;
    }

    private static String replyBody(OnboardingStep step) {
        return step.reply() instanceof TextMessage t ? t.body() : OnboardingMessages.BIRTH_PLACE_REASK;
    }

    /**
     * Applies or cancels a deletion (Constitution VII, FR-028).
     *
     * <p><b>Confirmed deletion goes through {@code UserAccountService.forget}</b>,
     * which is the one implementation of the hard delete — it removes the draft,
     * the turn records, the predictions, the charts and the birth data, anonymises
     * the user row and resets the onboarding position. This method must never
     * delete anything itself, or there would be two definitions of what "forget
     * me" means and only one of them would be maintained.
     */
    private OnboardingStep onDeleteConfirmation(AppUserRef user, OnboardingState before, OnboardingInput input) {
        Parsed<YesNoParser.YesNo> answer = yesNo.parse(textOf(input));
        if (!(answer instanceof Parsed.Value<YesNoParser.YesNo>(YesNoParser.YesNo said))) {
            // Neither yes nor no. For an irreversible act, "not yet" is the only
            // safe reading of an unclear answer.
            return stay(user, before, OnboardingMessages.FORGET_CONFIRM_REASK);
        }
        if (said == YesNoParser.YesNo.NO) {
            // Put them back where they were, derived from what still exists rather
            // than remembered — so cancelling cannot strand a half-finished flow.
            OnboardingState resumed = resumeState(user);
            return new OnboardingStep(
                    text(user, OnboardingMessages.FORGET_CANCELLED),
                    before,
                    transition(user, resumed),
                    OnboardingStep.Completion.IN_PROGRESS);
        }

        accounts.forget(user.id());
        log.info("forget-me completed for user {}", user.id());
        // forget() has already reset the position to NEW, so the next message from
        // this number starts from consent again (SC-010). The reply is built
        // without re-reading the user, which no longer has a phone number.
        return new OnboardingStep(
                new TextMessage(user.phoneE164(), OnboardingMessages.FORGET_DONE),
                before,
                OnboardingState.NEW,
                OnboardingStep.Completion.DELETED);
    }

    /**
     * Where this user stands, derived from what is stored rather than remembered.
     *
     * <p>Used when a deletion is cancelled: there is no column holding the state a
     * request interrupted, and adding one to support a cancel would be a schema
     * change in service of an edge case. Deriving it is robust and is also what
     * "resume" means everywhere else in this flow.
     */
    private OnboardingState resumeState(AppUserRef user) {
        if (births.load(user.id()).isPresent()) {
            return OnboardingState.ONBOARDED;
        }
        CollectedDraft draft = store.draft(user.id());
        if (draft.chosenCandidate().isPresent()) {
            return OnboardingState.AWAITING_CONFIRMATION;
        }
        if (!draft.candidates().isEmpty()) {
            return OnboardingState.AWAITING_PLACE_CHOICE;
        }
        if (draft.timeAnswered()) {
            return OnboardingState.AWAITING_BIRTH_PLACE;
        }
        if (draft.birthDate().isPresent()) {
            return OnboardingState.AWAITING_BIRTH_TIME;
        }
        if (draft.name().isPresent()) {
            return OnboardingState.AWAITING_BIRTH_DATE;
        }
        // A draft row exists only once consent is recorded (FR-006), so its mere
        // presence is what tells consent-given from never-asked.
        return store.hasDraft(user.id()) ? OnboardingState.AWAITING_NAME : OnboardingState.NEW;
    }

    // ---- helpers ---------------------------------------------------------

    private static String textOf(OnboardingInput input) {
        return switch (input) {
            case OnboardingInput.Text(String body) -> body;
            case OnboardingInput.Selection(String id) -> id;
        };
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    /** The recipient is the sender's own number — the flow never invents one. */
    private static OutboundMessage text(AppUserRef user, String body) {
        return new TextMessage(user.phoneE164(), body);
    }

    /** A re-ask: the state does not move (FR-012). */
    private OnboardingStep stay(AppUserRef user, OnboardingState before, String body) {
        return new OnboardingStep(text(user, body), before, before, OnboardingStep.Completion.IN_PROGRESS);
    }

    private OnboardingStep move(AppUserRef user, OnboardingState before, OnboardingState next, String body) {
        return new OnboardingStep(
                text(user, body), before, transition(user, next), OnboardingStep.Completion.IN_PROGRESS);
    }

    private OnboardingState transition(AppUserRef user, OnboardingState next) {
        store.state(user.id(), next);
        return next;
    }

    /** The question this state is waiting on, for a re-ask that is not about the answer. */
    private String currentQuestion(AppUserRef user, OnboardingState state) {
        return switch (state) {
            case NEW, AWAITING_CONSENT -> OnboardingMessages.CONSENT_ASK;
            case DECLINED -> OnboardingMessages.CONSENT_DECLINED;
            case AWAITING_NAME -> OnboardingMessages.NAME_ASK;
            case AWAITING_BIRTH_DATE -> OnboardingMessages.BIRTH_DATE_ASK;
            case AWAITING_BIRTH_TIME -> OnboardingMessages.BIRTH_TIME_ASK;
            case AWAITING_BIRTH_PLACE, AWAITING_PLACE_CHOICE -> OnboardingMessages.BIRTH_PLACE_ASK;
            case AWAITING_CONFIRMATION -> confirmText(user);
            case AWAITING_EDIT_VALUE, AWAITING_EDIT_CONFIRMATION -> OnboardingMessages.EDIT_WHICH_FIELD;
            // A crisis message while a deletion is pending still gets the support
            // line, and then the question it interrupted — which is the deletion
            // confirmation, not a birth detail.
            case AWAITING_DELETE_CONFIRMATION -> OnboardingMessages.FORGET_CONFIRM_ASK;
            case ONBOARDED -> OnboardingMessages.ALREADY_ONBOARDED;
        };
    }

    private String confirmText(AppUserRef user) {
        CollectedDraft draft = store.draft(user.id());
        return OnboardingMessages.confirmAsk(
                draft.name().orElse("—"),
                draft.birthDate().orElse(today()),
                draft.birthTime().orElse(LocalTime.NOON),
                draft.birthTimeKnown().orElse(false),
                draft.chosenCandidate().map(PlaceCandidate::displayName).orElse(draft.placeQuery().orElse("—")));
    }

    /**
     * The candidates as an interactive list, capped and with a way out.
     *
     * <p>The channel allows ten rows, so the cap is nine and the tenth is
     * "none of these" — without it a user whose town is not shown has no way
     * forward (research §9).
     */
    private OutboundMessage placeChoiceList(AppUserRef user, List<PlaceCandidate> candidates) {
        List<ListRow> rows = new ArrayList<>();
        for (PlaceCandidate c : candidates) {
            rows.add(new ListRow(c.id(), truncate(c.displayName()), describe(c)));
        }
        rows.add(new ListRow(
                OnboardingMessages.PLACE_CHOICE_NONE_ID,
                OnboardingMessages.PLACE_CHOICE_NONE_TITLE,
                OnboardingMessages.PLACE_CHOICE_NONE_DESCRIPTION));
        return new InteractiveListMessage(
                user.phoneE164(),
                OnboardingMessages.PLACE_CHOICE_HEADER,
                OnboardingMessages.PLACE_CHOICE_BODY,
                List.of(new ListSection(OnboardingMessages.PLACE_CHOICE_SECTION, rows)));
    }

    /** The channel's row-title bound; the full label goes in the description. */
    private static String truncate(String title) {
        return title.length() <= 24 ? title : title.substring(0, 23) + "…";
    }

    private static String describe(PlaceCandidate c) {
        String region = c.adminRegion() == null || c.adminRegion().isBlank() ? "" : c.adminRegion() + ", ";
        return region + c.country();
    }

    /**
     * Routes a reply through the output stage so the support line reaches it
     * (FR-032a). Product copy carries no secret and no sensitivity, so the only
     * decoration it can receive is that line.
     */
    private OutboundMessage decorated(AppUserRef user, String body, SelfHarmSignal selfHarm) {
        var result = outputStage.decorate(
                new OutputRequest(body, Sensitivity.NONE, selfHarm, user.phoneE164(), List.of()));
        return text(user, result.text());
    }
}
