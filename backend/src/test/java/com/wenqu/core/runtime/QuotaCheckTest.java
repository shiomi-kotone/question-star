package com.wenqu.core.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.runtime.QuotaCheck.Decision;
import com.wenqu.core.runtime.QuotaCheck.Quota;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** DST-10 配额的判断。期望值按规则手写。 */
class QuotaCheckTest {

    private static Quota quota(long id, String condition, int limit, boolean active, long filled) {
        return new Quota(id, "配额" + id, QuotaCheck.parse(condition), limit, active, filled);
    }

    private final List<Quota> quotas = List.of(
            quota(2, "{性别} = \"男\"", 5, true, 1),
            quota(1, "{性别} = \"女\"", 2, true, 2),
            quota(3, "{年级} = \"大一\"", 1, false, 4));

    @Test
    void fullQuotaScreensOnlyPeopleNotYetAdmitted() {
        Decision woman = QuotaCheck.decide(quotas, Map.of("性别", "女"), Set.of());
        assertThat(woman.screened()).isTrue();
        assertThat(woman.screenedBy().id()).isEqualTo(1);
        assertThat(woman.matched()).containsExactly(1L);
        assertThat(woman.admitted()).isEmpty();

        // 作答中已经放行过：配额后来满了也不再拦。
        Decision admittedBefore = QuotaCheck.decide(quotas, Map.of("性别", "女"), List.of(1L));
        assertThat(admittedBefore.screened()).isFalse();
        assertThat(admittedBefore.admitted()).containsExactly(1L);
    }

    @Test
    void openQuotaAdmitsAndInactiveQuotaOnlyCounts() {
        Decision man = QuotaCheck.decide(quotas, Map.of("性别", "男", "年级", "大一"), List.of());
        assertThat(man.screened()).isFalse();
        assertThat(man.matched()).containsExactly(2L, 3L);
        // 停用的配额满了也不拦，也不算放行。
        assertThat(man.admitted()).containsExactly(2L);
    }

    @Test
    void unansweredConditionNeverScreens() {
        Decision nothing = QuotaCheck.decide(quotas, Map.of(), List.of());
        assertThat(nothing.screened()).isFalse();
        assertThat(nothing.matched()).isEmpty();
        assertThat(nothing.admitted()).isEmpty();
    }

    @Test
    void screenedPersonKeepsNoNewAdmission() {
        // 同时落进已满的 1 号和没满的 2 号（条件重叠）：被 1 号筛掉，也不占 2 号的名额。
        List<Quota> overlapping = List.of(quota(1, "{年龄} >= 18", 9, true, 9), quota(2, "{年龄} >= 20", 9, true, 0));
        Decision decision = QuotaCheck.decide(overlapping, Map.of("年龄", 21.0), List.of());
        assertThat(decision.screenedBy().id()).isEqualTo(1);
        assertThat(decision.matched()).containsExactly(1L, 2L);
        assertThat(decision.admitted()).isEmpty();
    }

    @Test
    void variablesAndBadFunctions() {
        assertThat(QuotaCheck.variables(QuotaCheck.parse("{性别} = \"女\" and {年级} in [\"大一\", \"大二\"] or {性别} = \"男\"")))
                .containsExactly("性别", "年级");
        assertThat(QuotaCheck.matches(QuotaCheck.parse("nope({性别})"), Map.of("性别", "女"))).isFalse();
    }
}
