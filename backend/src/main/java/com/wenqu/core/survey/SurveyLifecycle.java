package com.wenqu.core.survey;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** 问卷状态机（MGT-05），和 docs/领域模型.md 的状态图一一对应。删除是单独的软删除字段，不算状态。 */
public final class SurveyLifecycle {

    public enum State {
        DRAFT("draft"), COLLECTING("collecting"), PAUSED("paused"), ENDED("ended"), ARCHIVED("archived");

        private final String wire;

        State(String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }

        public static State of(String wire) {
            for (State state : values()) {
                if (state.wire.equals(wire)) {
                    return state;
                }
            }
            throw new IllegalArgumentException("未知状态：" + wire);
        }
    }

    public enum Action {
        PUBLISH("发布"), PAUSE("暂停"), RESUME("恢复"), END("结束"), REOPEN("重新开放"), ARCHIVE("归档"), UNARCHIVE("取消归档");

        private final String label;

        Action(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private static final Map<State, Map<Action, State>> TRANSITIONS = Map.of(
            State.DRAFT, Map.of(Action.PUBLISH, State.COLLECTING),
            State.COLLECTING, Map.of(Action.PUBLISH, State.COLLECTING, Action.PAUSE, State.PAUSED, Action.END, State.ENDED),
            State.PAUSED, Map.of(Action.PUBLISH, State.PAUSED, Action.RESUME, State.COLLECTING, Action.END, State.ENDED),
            State.ENDED, Map.of(Action.PUBLISH, State.ENDED, Action.REOPEN, State.COLLECTING, Action.ARCHIVE, State.ARCHIVED),
            State.ARCHIVED, Map.of(Action.UNARCHIVE, State.ENDED));

    private SurveyLifecycle() {
    }

    public static Optional<State> next(State current, Action action) {
        return Optional.ofNullable(TRANSITIONS.get(current).get(action));
    }

    public static Set<Action> available(State current) {
        return TRANSITIONS.get(current).keySet();
    }

    /** 只有收集中的问卷接受新答卷。 */
    public static boolean acceptsResponses(State state) {
        return state == State.COLLECTING;
    }
}
