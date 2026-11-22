package com.wenqu.core.scale;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import tools.jackson.databind.json.JsonMapper;

final class ScaleFixtures {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    static final Path DEMO = Path.of("..", "protocol", "samples", "scale-demo-study-engagement.json");

    private ScaleFixtures() {}

    static ScaleDefinition parse(String source) {
        return JSON.readValue(source, ScaleDefinition.class);
    }

    static String demoText() throws IOException {
        return Files.readString(DEMO, StandardCharsets.UTF_8);
    }

    static ScaleDefinition demo() throws IOException {
        return parse(demoText());
    }

    static ScaleDefinition resource(String name) throws IOException {
        try (InputStream in = ScaleFixtures.class.getResourceAsStream("/scales/" + name)) {
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }
}
