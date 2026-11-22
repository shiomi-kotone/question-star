package com.wenqu.core.survey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.wenqu.core.survey.SurveyLifecycle.Action;
import com.wenqu.core.survey.SurveyLifecycle.State;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

/** MGT-05：期望表按 docs/领域模型.md 第三节状态图手写，不从被测代码取。 */
class SurveyLifecycleTest {

    /**
     * 状态图的边。发布后再次发布（功能细化第六节）不改变状态，状态图没有画这三条自环，
     * 这里按第六节和状态表“改新草稿”列出。
     */
    private static final Map<State, Map<Action, State>> ALLOWED = Map.of(
            State.DRAFT, Map.of(Action.PUBLISH, State.COLLECTING),
            State.COLLECTING, Map.of(
                    Action.PUBLISH, State.COLLECTING,
                    Action.PAUSE, State.PAUSED,
                    Action.END, State.ENDED),
            State.PAUSED, Map.of(
                    Action.PUBLISH, State.PAUSED,
                    Action.RESUME, State.COLLECTING,
                    Action.END, State.ENDED),
            State.ENDED, Map.of(
                    Action.PUBLISH, State.ENDED,
                    Action.REOPEN, State.COLLECTING,
                    Action.ARCHIVE, State.ARCHIVED),
            State.ARCHIVED, Map.of(Action.UNARCHIVE, State.ENDED));

    static Stream<Arguments> everyStateAndAction() {
        return Arrays.stream(State.values()).flatMap(state -> Arrays.stream(Action.values())
                .map(action -> arguments(state, action, ALLOWED.get(state).get(action))));
    }

    @ParameterizedTest(name = "{0} + {1} -> {2}")
    @MethodSource("everyStateAndAction")
    void transitionMatchesStateDiagram(State state, Action action, State expected) {
        if (expected == null) {
            assertThat(SurveyLifecycle.next(state, action)).isEmpty();
        } else {
            assertThat(SurveyLifecycle.next(state, action)).contains(expected);
        }
    }

    @Test
    void tableCoversFiveStatesAndSevenActions() {
        assertThat(everyStateAndAction()).hasSize(35);
    }

    @ParameterizedTest
    @EnumSource(State.class)
    void availableActionsAreExactlyTheAllowedOnes(State state) {
        assertThat(SurveyLifecycle.available(state)).containsExactlyInAnyOrderElementsOf(ALLOWED.get(state).keySet());
    }

    @ParameterizedTest
    @EnumSource(State.class)
    void onlyCollectingAcceptsResponses(State state) {
        assertThat(SurveyLifecycle.acceptsResponses(state)).isEqualTo(state == State.COLLECTING);
    }

    @Test
    void wireNamesRoundTrip() {
        assertThat(Arrays.stream(State.values()).map(State::wire).toList())
                .isEqualTo(List.of("draft", "collecting", "paused", "ended", "archived"));
        for (State state : State.values()) {
            assertThat(State.of(state.wire())).isEqualTo(state);
        }
    }

    @Test
    void unknownWireNameIsRejected() {
        assertThatThrownBy(() -> State.of("deleted")).isInstanceOf(IllegalArgumentException.class);
    }
}
