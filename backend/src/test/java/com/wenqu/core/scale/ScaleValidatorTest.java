package com.wenqu.core.scale;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.scale.ScaleValidator.Issue;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

class ScaleValidatorTest {

    private final ScaleValidator validator = new ScaleValidator();

    private List<String> errorCodes(String source) {
        return validator.validate(ScaleFixtures.parse(source)).stream().filter(Issue::isError).map(Issue::code).toList();
    }

    @Test
    void demoScaleHasNoErrors() throws IOException {
        assertThat(errorCodes(ScaleFixtures.demoText())).isEmpty();
    }

    @Test
    void itemMustReferToAnExistingDimension() throws IOException {
        String source = ScaleFixtures.demoText().replace("\"id\": \"e2\", \"text\": { \"zh\": \"【演示】遇到难题时，我会坚持解决。\" }, \"dimension\": \"effort\"",
                "\"id\": \"e2\", \"text\": { \"zh\": \"【演示】遇到难题时，我会坚持解决。\" }, \"dimension\": \"nope\"");
        assertThat(errorCodes(source)).contains("SCALE_UNKNOWN_DIMENSION");
    }

    @Test
    void realInstrumentMustBeVerifiedAgainstTheOriginal() throws IOException {
        String source = ScaleFixtures.demoText().replace("\"demo\": true", "\"demo\": false");
        assertThat(errorCodes(source)).contains("SCALE_NOT_VERIFIED");
    }

    @Test
    void excludedScaleCannotBeImported() throws IOException {
        String source = ScaleFixtures.demoText().replace("\"usage\": \"embed\"", "\"usage\": \"excluded\"");
        assertThat(errorCodes(source)).contains("SCALE_EXCLUDED");
    }

    @Test
    void duplicateItemIdIsAnError() throws IOException {
        String source = ScaleFixtures.demoText().replace("\"id\": \"e2\"", "\"id\": \"e1\"");
        assertThat(errorCodes(source)).contains("SCALE_DUPLICATE_ID");
    }

    @Test
    void reverseOnRecodedOptionsWarnsAboutDoubleReversal() throws IOException {
        ScaleDefinition recoded = ScaleFixtures.resource("recode-formula.json");
        assertThat(validator.validate(recoded)).isEmpty();

        ScaleDefinition.Item flipped = new ScaleDefinition.Item("a", recoded.items().get(0).text(), "d", "recoded", true);
        ScaleDefinition changed = new ScaleDefinition(recoded.schemaVersion(), recoded.id(), recoded.version(), recoded.kind(), recoded.demo(),
                recoded.name(), recoded.abbreviation(), recoded.license(), recoded.audience(), recoded.transcription(), recoded.responseScales(),
                recoded.dimensions(), List.of(flipped, recoded.items().get(1), recoded.items().get(2)), recoded.scoring());
        assertThat(validator.validate(changed)).extracting(Issue::code).containsExactly("SCALE_DOUBLE_REVERSE");
    }
}
